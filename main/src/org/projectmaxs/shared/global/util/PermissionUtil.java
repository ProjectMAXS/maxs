/*
    This file is part of Project MAXS.

    MAXS and its modules is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    MAXS is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with MAXS.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.projectmaxs.shared.global.util;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnCancelListener;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.PermissionInfo;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

public class PermissionUtil {

	private static final Log LOG = Log.getLog();

	private static final AtomicInteger NEXT_REQUEST_CODE = new AtomicInteger();

	private static final Map<Integer, PendingRequestData> PENDING_REQUESTS = new ConcurrentHashMap<>();

	private static final String EXTRA_REQUEST_CODE = PermissionUtil.class.getName()
			+ ".REQUEST_CODE";

	/**
	 * Same value as android.Manifest.permission.POST_NOTIFICATIONS, which was added in API level 33.
	 */
	private static final String POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

	private static class PendingRequestData {
		PendingRequestData(String[] permissionsToRequest, Intent postServiceIntent) {
			this.permissionsToRequest = permissionsToRequest;
			this.postServiceIntent = postServiceIntent;
		}

		public final String[] permissionsToRequest;
		public final Intent postServiceIntent;
	}

	/**
	 * Check if the requested permissions have been granted. Request them if not. This does nothing
	 * if the Android version is lower than 6.0.
	 * <p>
	 * Android 10 and higher do not allow to show the request if the app is in the background. On
	 * those versions the permissions are only requested if the given context is an Activity.
	 * </p>
	 *
	 * @param context
	 *            a Context.
	 * @param postServiceIntent
	 *            a optional service intent, fired after the user granted all permissions.
	 * @return <code>true</code> if the permissions are ok, <code>false</code>otherwise.
	 */
	@TargetApi(23)
	public static boolean checkAndRequestIfNecessary(Context context, Intent postServiceIntent) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
			return true;
		}

		List<String> permissionsToRequest = getMissingPermissions(context);
		if (permissionsToRequest.isEmpty()) {
			return true;
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !(context instanceof Activity)) {
			LOG.i("Can not request the following permissions from the background: "
					+ SharedStringUtil.listCollection(permissionsToRequest) + '.');
			return false;
		}

		LOG.i("Going to request the following permissions: "
				+ SharedStringUtil.listCollection(permissionsToRequest) + '.');

		String[] permissionToRequestArray = permissionsToRequest
				.toArray(new String[permissionsToRequest.size()]);
		int request = NEXT_REQUEST_CODE.incrementAndGet();
		PENDING_REQUESTS.put(request, new PendingRequestData(permissionToRequestArray, postServiceIntent));

		Intent intent = new Intent(context, RequestPermissionDialog.class);
		intent.putExtra(EXTRA_REQUEST_CODE, request);
		if (!(context instanceof Activity)) {
			intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		}
		context.startActivity(intent);
		return false;
	}

	/**
	 * Get the permissions which this app requests, but which the user still has to grant.
	 */
	@TargetApi(23)
	private static List<String> getMissingPermissions(Context context) {
		PackageManager packageManager = context.getPackageManager();

		PackageInfo packageInfo;
		try {
			packageInfo = packageManager.getPackageInfo(context.getPackageName(),
					PackageManager.GET_PERMISSIONS);
		} catch (NameNotFoundException e) {
			throw new AssertionError(e);
		}

		List<String> missingPermissions = new LinkedList<>();
		if (packageInfo.requestedPermissions == null) return missingPermissions;

		for (String permission : packageInfo.requestedPermissions) {
			if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
				continue;
			}
			if (!isPermissionRequired(packageManager, permission)) {
				continue;
			}

			PermissionInfo permissionInfo;
			try {
				permissionInfo = packageManager.getPermissionInfo(permission, 0);
			} catch (NameNotFoundException e) {
				// Happens for MAXS permissions if MAXS main is not installed.
				LOG.w("Unknown permission " + permission, e);
				continue;
			}
			int protection = permissionInfo.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
			if (protection != PermissionInfo.PROTECTION_DANGEROUS) {
				continue;
			}

			missingPermissions.add(permission);
		}
		return missingPermissions;
	}

	/**
	 * Check if a MAXS component requires the given permission, which is one of its requested
	 * permissions, on this device in order to work.
	 *
	 * @return <code>false</code> if it does not matter that the permission is not granted.
	 */
	public static boolean isPermissionRequired(PackageManager packageManager, String permission) {
		if (POST_NOTIFICATIONS.equals(permission)) {
			// Android 13 and higher implicitly add this permission to apps which target an older
			// version. MAXS works without it, only its notifications are not shown. And such apps can
			// not request this permission.
			return false;
		}
		if (!permission.startsWith("android.permission.")) {
			return true;
		}
		try {
			packageManager.getPermissionInfo(permission, 0);
		} catch (NameNotFoundException e) {
			// This Android version does not know the permission. For example,
			// FOREGROUND_SERVICE_SPECIAL_USE was added with Android 14.
			return false;
		}
		return true;
	}

	/**
	 * A invisible activity. It will only show an {@link AlertDialog} explaining the user what this
	 * MAXS components needs some permissions and that the user should grant them.
	 */
	@TargetApi(23)
	public static class RequestPermissionDialog extends Activity {

		@Override
		public void onCreate(Bundle savedInstanceState) {
			super.onCreate(savedInstanceState);

			final int requestCode = getIntent().getIntExtra(EXTRA_REQUEST_CODE, -1);
			final PendingRequestData pendingRequestData = PENDING_REQUESTS.get(requestCode);
			if (pendingRequestData == null) {
				// Our process was restarted in the meantime.
				LOG.w("Could not find request for " + requestCode);
				finish();
				return;
			}

			AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(this);

			TextView textView = new TextView(this);
			textView.setText(RTool.getStringId(this, "request_permission_info"));
			dialogBuilder.setView(textView);

			dialogBuilder.setPositiveButton(RTool.getStringId(this, "proceed"),
					new OnClickListener() {
						@Override
						public void onClick(DialogInterface dialog, int which) {
							requestPermissions(pendingRequestData.permissionsToRequest,
									requestCode);
						}
					});

			dialogBuilder.setOnCancelListener(new OnCancelListener() {
				@Override
				public void onCancel(DialogInterface dialog) {
					PENDING_REQUESTS.remove(requestCode);
					finish();
				}
			});

			dialogBuilder.create().show();
		}

		@Override
		public void onRequestPermissionsResult(int requestCode, String[] permissions,
				int[] grantResults) {

			final PendingRequestData pendingRequestData = PENDING_REQUESTS.remove(requestCode);
			if (pendingRequestData == null) {
				LOG.w("Could not find request for " + requestCode);
				finish();
				return;
			}

			if (permissions.length == 0) {
				LOG.d("User cancelled permission dialog");
				finish();
				return;
			}

			List<String> deniedPermissions = new ArrayList<>(permissions.length);
			for (int i = 0; i < permissions.length; i++) {
				if (grantResults[i] == PackageManager.PERMISSION_GRANTED) {
					LOG.i("User granted " + permissions[i] + ". \\o/");
					continue;
				}
				LOG.w("User did not grant " + permissions[i] + ". :(");
				deniedPermissions.add(permissions[i]);
			}

			if (!deniedPermissions.isEmpty()) {
				StringBuilder sb = new StringBuilder();
				sb.append(RTool.getString(this, "request_permission_denied"));
				sb.append(SharedStringUtil.listCollection(deniedPermissions));
				sb.append('.');
				Toast.makeText(this, sb, Toast.LENGTH_LONG).show();
			} else if (pendingRequestData.postServiceIntent != null) {
				LOG.i("User granted *all* permissions. PostServiceIntent set, starting "
						+ pendingRequestData.postServiceIntent);
				this.startService(pendingRequestData.postServiceIntent);
			}

			// We are done here
			finish();
		}
	}
}
