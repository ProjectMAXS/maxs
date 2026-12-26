package org.projectmaxs.main.activities;

import java.util.Collections;
import java.util.List;

import org.projectmaxs.main.MAXSService;
import org.projectmaxs.main.MAXSService.StartStopListener;
import org.projectmaxs.main.R;
import org.projectmaxs.main.Settings;
import org.projectmaxs.main.TransportRegistry;
import org.projectmaxs.main.TransportRegistry.ChangeListener;
import org.projectmaxs.main.util.ComponentUtil;
import org.projectmaxs.main.util.Constants;
import org.projectmaxs.main.util.PermCheck.PermCheckAsyncTask;
import org.projectmaxs.shared.global.util.ActivityUtil;
import org.projectmaxs.shared.global.util.AndroidDozeUtil;
import org.projectmaxs.shared.global.util.DialogUtil;
import org.projectmaxs.shared.global.util.Log;
import org.projectmaxs.shared.global.util.PackageManagerUtil;
import org.projectmaxs.shared.global.util.SpannedUtil;
import org.projectmaxs.shared.maintransport.TransportConstants;
import org.projectmaxs.shared.maintransport.TransportInformation;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

public class MainActivity extends Activity {

	private static final Log LOG = Log.getLog();

	private static final String INTEGRITY_STATUS_KEY = "INTEGRITY_STATUS_KEY";

	private Settings mSettings;
	private StartStopListener mListener;

	private Button mStartStopButton;
	private ListView mTransportList;
	private TransportInformationAdapter mTIAdapter;
	private TextView mIntegrityStatus;

	private List<TransportInformation> mTransportInformationList;
	private TransportRegistry.ChangeListener mTransportRegistryListener = new TransportRegistry.ChangeListener() {
		@Override
		public void transportUnregistered(final TransportInformation transportInformation) {
			runOnUiThread(new Runnable() {
				@Override
				public void run() {
					mTransportInformationList.remove(transportInformation);
					sortAndNotify();
				}
			});
		}

		@Override
		public void transportRegistered(final TransportInformation transportInformation) {
			runOnUiThread(new Runnable() {
				@Override
				public void run() {
					mTransportInformationList.add(transportInformation);
					sortAndNotify();
				}
			});
		}

		private void sortAndNotify() {
			Collections.sort(mTransportInformationList);
			mTIAdapter.notifyDataSetChanged();
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.main);

		mSettings = Settings.getInstance(this);

		// Views
		mStartStopButton = (Button) findViewById(R.id.buttonStartStop);
		mTransportList = (ListView) findViewById(R.id.transportsList);
		mIntegrityStatus = (TextView) findViewById(R.id.textIntegrityStatus);

		mStartStopButton.setOnClickListener(new OnClickListener() {
			@Override
			public void onClick(View v) {
				if (!MAXSService.isRunning() && askToGrantTransportPermission()) return;

				if (!TransportRegistry.getInstance(MainActivity.this)
						.isAtLeastOneTransportInstalled()) {
					DialogUtil
							.displayPackageInstallDialog(
									"In order to use MAXS you need to have at least one transport installed. "
											+ "We recommend the XMPP transport, which you can install now if you want."
											+ "Note: If you are sure that you have already installed a MAXS transport,"
											+ "try reinstalling this transport again.",
									TransportConstants.TRANSPORT_XMPP, MainActivity.this);
					return;
				}

				String action;
				if (MAXSService.isRunning()) {
					action = Constants.ACTION_STOP_SERVICE;
				} else {
					action = Constants.ACTION_START_SERVICE;
				}
				final Intent intent = new Intent(MainActivity.this, MAXSService.class);
				intent.setAction(action);
				startService(intent);
			}
		});
		mListener = new StartStopListener() {
			@Override
			public void onServiceStart(final MAXSService service) {
				serviceRunning();
			}
			@Override
			public void onServiceStop(final MAXSService service) {
				serviceNotRunning();
			}
		};
		MAXSService.addStartStopListener(mListener);
		if (MAXSService.isRunning()) {
			serviceRunning();
		} else {
			serviceNotRunning();
		}

		// Only if MAXS is opened, but not if this activity is re-created, e.g., because the device was
		// rotated. Otherwise MAXS would start again after the user stopped it.
		if (savedInstanceState == null && mSettings.connectOnMainScreen()
				&& !MAXSService.isRunning()) {
			LOG.d("connectOnMainScreen enabled and service not running, calling startService");
			Intent intent = new Intent(this, MAXSService.class);
			intent.setAction(Constants.ACTION_START_SERVICE);
			startService(intent);
		}

		// Race condition between getCopyAddListener and new
		// TransportInformationAdapter
		mTransportInformationList = TransportRegistry.getInstance(this).getCopyAddListener(
				mTransportRegistryListener);
		mTIAdapter = new TransportInformationAdapter(this, mTransportInformationList);
		mTransportList.setAdapter(mTIAdapter);

		// request all transports to update their status
		for (TransportInformation ti : mTransportInformationList) {
			Intent intent = new Intent(TransportConstants.ACTION_REQUEST_TRANSPORT_STATUS);
			intent.setClassName(ti.getTransportPackage(), ti.getTransportPackage()
					+ TransportConstants.TRANSPORT_SERVICE);
			startService(intent);
		}

		if (savedInstanceState != null && savedInstanceState.containsKey(INTEGRITY_STATUS_KEY)) {
			mIntegrityStatus.setText(savedInstanceState.getCharSequence(INTEGRITY_STATUS_KEY));
			LOG.d("onCreate: SavedInstanceState did contain INTEGRITY_STATUS_KEY. Information restored");
		} else {
			mSettings.setPermCheckTimestamp(-1);
			LOG.d("onCreate: SavedInstanceState null or did *not* contain INTEGRITY_STATUS_KEY. Information *not* restored");
		}

		if (savedInstanceState == null) {
			AndroidDozeUtil.requestWhitelistIfNecessary(this, mSettings.getSharedPreferences(),
					R.string.doze_ask_for_whitelist, R.string.doze_do_not_whitelist,
					R.string.doze_ask_again, R.string.doze_whitelist);
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		MAXSService.removeStartStopListener(mListener);
		TransportRegistry.getInstance(this).removeChangeListener(mTransportRegistryListener);
	}

	@Override
	public void onResume() {
		super.onResume();

		ComponentUtil.requestRegistrationOfUnregistered(this);

		final long RECHECK_PERIOD = 1000 * 60 * 60; // 60 minutes
		long millies = System.currentTimeMillis();
		long permCheckTimestamp = mSettings.getPermCheckTimestamp();
		if (permCheckTimestamp == -1 || millies - permCheckTimestamp > RECHECK_PERIOD) {
			new PermCheckAsyncTask(mIntegrityStatus, this).execute(this);
			mSettings.setPermCheckTimestamp(millies);
		}
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		outState.putCharSequence(INTEGRITY_STATUS_KEY, mIntegrityStatus.getText());
	}

	private void status(final String startStopButtonText) {
		MainActivity.this.runOnUiThread(new Runnable() {
			@Override
			public void run() {
				mStartStopButton.setText(startStopButtonText);
			}
		});
	}

	class TransportInformationAdapter extends ArrayAdapter<TransportInformation> {
		final List<TransportInformation> mData;
		final Context mContext;

		public TransportInformationAdapter(Context context, List<TransportInformation> data) {
			super(context, R.layout.transports_listview_row, data);
			mData = data;
			mContext = context;
		}

		@Override
		public View getView(int position, View convertView, ViewGroup parent) {
			if (mData.size() <= position) return null;

			final TransportInformation ti = mData.get(position);
			final String transportName = ti.getTransportName();
			final String transportPackage = ti.getTransportPackage();
			final String transportStatus = TransportRegistry.getInstance(mContext).getStatus(
					transportPackage);
			View row = convertView;

			if (row == null) {
				LayoutInflater inflater = MainActivity.this.getLayoutInflater();
				row = inflater.inflate(R.layout.transports_listview_row, parent, false);

			} else {
				ChangeListener cl = (ChangeListener) row.getTag();
				TransportRegistry.getInstance(mContext).removeChangeListener(cl);
			}

			final TextView textTransportName = (TextView) row.findViewById(R.id.textTransportName);
			final TextView textTransportPackage = (TextView) row
					.findViewById(R.id.textTransportPackage);
			final TextView textTransportStatus = (TextView) row
					.findViewById(R.id.textTransportStatus);
			final Button more = (Button) row.findViewById(R.id.buttonTransportMore);

			ChangeListener cl = new ChangeListener() {
				@Override
				public void transportStatusChanged(String changedTransportPackage, String status) {
					if (transportPackage.equals(changedTransportPackage))
						setText(textTransportStatus, status);
				}
			};
			row.setTag(cl);
			TransportRegistry.getInstance(mContext).addChangeListener(cl);

			final Intent intent = ComponentUtil.createTransportSettingsIntent(transportPackage);
			more.setOnClickListener(new OnClickListener() {
				@Override
				public void onClick(View v) {
					startActivity(intent);
				}
			});
			textTransportName.setText(transportName);
			textTransportPackage.setText(transportPackage);
			textTransportStatus.setText(transportStatus);

			return row;
		}
	}

	private void setText(final TextView textView, final String text) {
		runOnUiThread(new Runnable() {
			@Override
			public void run() {
				textView.setText(text);
			}
		});
	}

	/**
	 * Take actions for MainActivity if the service is running. This includes:
	 * - Set the text of the start/stop button to 'stop'
	 */
	private void serviceRunning() {
		status(getString(R.string.stopService));
	}

	/**
	 * Take actions for MainActivity if the service is not running. This includes:
	 * - Set the text of the start/stop button to 'start'
	 */
	private void serviceNotRunning() {
		status(getString(R.string.startService));
	}

	public void openAdvancedSettings(View view) {
		startActivity(new Intent(this, AdvancedSettings.class));
	}

	public void openModules(View view) {
		startActivity(new Intent(this, Modules.class));
	}

	public void openImportExportSettings(View view) {
		startActivity(new Intent(this, ImportExportSettings.class));
	}

	public void discoverComponents(View view) {
		ComponentUtil.requestRegistration(this);
		// On older versions the transport asks for the permission when it is requested to register.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) askToGrantTransportPermission();
	}

	/**
	 * A transport can not register until the user granted it the permission to use MAXS main. But
	 * since Android 10 the transport can only ask for the permission if one of its activities is
	 * visible.
	 *
	 * @return <code>true</code> if there is such a transport and the user was asked.
	 */
	private boolean askToGrantTransportPermission() {
		// Older Android versions only grant permissions when a component is installed.
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false;

		final String transportPackage = ComponentUtil.getTransportWithMissingPermission(this);
		if (transportPackage == null) return false;

		new AlertDialog.Builder(this)
				.setMessage(getString(R.string.transport_missing_permission, transportPackage))
				.setNegativeButton(R.string.close, null)
				// Transports before 0.5.20 do not ask for the permission in their activity. And if the
				// user denied the permission permanently, then it can only be granted there.
				.setNeutralButton(R.string.app_info, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int which) {
						Intent intent = new Intent(
								android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
						intent.setData(Uri.fromParts("package", transportPackage, null));
						startActivity(intent);
					}
				})
				.setPositiveButton(R.string.proceed, new DialogInterface.OnClickListener() {
					@Override
					public void onClick(DialogInterface dialog, int which) {
						startActivity(
								ComponentUtil.createTransportSettingsIntent(transportPackage));
					}
				}).show();
		return true;
	}

	public void showAbout(View view) {
		SpannableStringBuilder sb = SpannedUtil.createdAboutDialog(this, "main", R.string.app_name,
				R.string.version, R.string.copyright, R.string.authors, R.string.gplv3);

		sb.append(getResources().getText(R.string.info)).append('\n');

		ActivityUtil.showSimpleTextView(this, sb, R.string.close);
	}

	public void donate(View view) {
		final Intent BTC_INTENT = new Intent(Intent.ACTION_VIEW,
				Uri.parse("bitcoin:bc1qu482c0tngkcvx3q7mrm8zmuldrh2f2lrh26ym0"));
		final Intent DONATE_INTENT = new Intent(Intent.ACTION_VIEW,
				Uri.parse("http://projectmaxs.org/homepage/index.html#Donate"));

		AlertDialog.Builder builder = new AlertDialog.Builder(this);
		builder.setMessage("Do you want to donate directly with help of an Android Bitcoin Client, or do you want to view the \"Donate\" section on projectmaxs.org in a browser?");
		// We don't set the negative button with cancel here, as it's not really necessary
		builder.setPositiveButton("Bitcoin", new DialogInterface.OnClickListener() {
			@Override
			public void onClick(DialogInterface dialog, int which) {
				if (PackageManagerUtil.getInstance(MainActivity.this).isIntentAvailable(BTC_INTENT)) {
					startActivity(BTC_INTENT);
				} else {
					DialogUtil
							.displayPackageInstallDialog(
									"No Bitcoin Client found. Please consider installing \"Bitcoin Wallet\"",
									"de.schildbach.wallet", MainActivity.this);
				}
			}
		});
		builder.setNeutralButton("View \"Donate\" section", new DialogInterface.OnClickListener() {
			@Override
			public void onClick(DialogInterface dialog, int which) {
				startActivity(DONATE_INTENT);
			}
		});

		builder.show();
	}
}
