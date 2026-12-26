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

package org.projectmaxs.shared.transport;


import org.projectmaxs.shared.global.GlobalConstants;
import org.projectmaxs.shared.global.jul.JULHandler;
import org.projectmaxs.shared.global.util.Log;
import org.projectmaxs.shared.global.util.RTool;
import org.projectmaxs.shared.global.util.ServiceUtil;
import org.projectmaxs.shared.maintransport.TransportConstants;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;

public abstract class MAXSTransportService extends Service {
	static {
		JULHandler.setAsDefaultUncaughtExceptionHandler();
	}

	private static final String NOTIFICATION_CHANNEL_ID = "maxs-transport";

	private static final int NOTIFICATION_ID = 1;

	private static final String SHARED_PREFERENCES_NAME = "MAXSTransportService";

	private static final Log LOG = Log.getLog();

	private static final String IS_RUNNING_KEY = "isRunning";

	/**
	 * Non persistent state boolean, used to track differences in the persistently saved state.
	 */
	private static volatile boolean sIsRunning = false;

	/**
	 * SharedPreferences exclusively to persistently save the service state.
	 */
	private static SharedPreferences sSharedPreferences;

	/**
	 * Guards sForegroundService, sStatus and everything that posts or removes the notification.
	 */
	private static final Object NOTIFICATION_LOCK = new Object();

	/**
	 * The service instance which is currently a foreground service, or <code>null</code>.
	 */
	private static MAXSTransportService sForegroundService;

	private static String sStatus = "";

	private volatile Looper mServiceLooper;
	private volatile ServiceHandler mServiceHandler;
	private final String mName;

	private final class ServiceHandler extends Handler {
		public ServiceHandler(Looper looper) {
			super(looper);
		}

		@Override
		public void handleMessage(Message msg) {
			onHandleIntent((Intent) msg.obj);
			// Do not use stopSelf() here, as this would lose a start request which was not yet
			// delivered. With the start ID, Android only stops the service if this was the last intent.
			if (!isRunning()) stopSelfResult(msg.arg1);
		}
	}

	public MAXSTransportService(String name) {
		super();
		mName = name;
	}

	/**
	 * Create the notification channel for the notification of the foreground service.
	 * <p>
	 * Activities of the transport should also call this: Android 13 and higher do not show the
	 * notifications of an app until the user allowed it. Since MAXS targets a lower version, it can
	 * not ask for this permission. Instead Android asks the user on its own, but only if one of the
	 * app's activities is shown and if the app has already created a notification channel.
	 * </p>
	 */
	public static void createNotificationChannel(Context context) {
		if (Build.VERSION.SDK_INT < 26) return;

		String name = RTool.getString(context, "transport_notification_channel");
		String description = RTool.getString(context, "transport_notification_channel_desc");
		// The system does not accept anything lower for the notification of a foreground service.
		int importance = NotificationManager.IMPORTANCE_LOW;

		NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
		channel.setDescription(description);
		channel.setShowBadge(false);

		NotificationManager notificationManager = context.getSystemService(NotificationManager.class);
		notificationManager.createNotificationChannel(channel);
	}

	@Override
	public void onCreate() {
		super.onCreate();

		createNotificationChannel(this);

		// Do not set an UncaughtExceptionHandler which swallows the exception here: This would leave
		// a running service without a thread that processes its intents. Letting the process crash
		// instead allows Android to restart this sticky service.
		HandlerThread thread = new HandlerThread("MAXSTransportService[" + mName + "]");
		thread.start();

		mServiceLooper = thread.getLooper();
		mServiceHandler = new ServiceHandler(mServiceLooper);
		sSharedPreferences = getServiceStatePreferences(this);
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		// If the service is destroyed without a previous STOP_SERVICE, then the persistent state is
		// still 'running', and the next service instance has to recover it.
		sIsRunning = false;
		synchronized (NOTIFICATION_LOCK) {
			if (sForegroundService == this) {
				sForegroundService = null;
				((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
						.cancel(NOTIFICATION_ID);
			}
		}
		mServiceLooper.quit();
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	public void performInServiceHandler(Intent intent, int startId) {
		Message msg = mServiceHandler.obtainMessage();
		msg.obj = intent;
		msg.arg1 = startId;
		msg.what = intent.getAction().hashCode();
		mServiceHandler.sendMessage(msg);
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		// The intent is null if Android restarted this sticky service after its process was killed.
		final String action = intent == null ? null : intent.getAction();
		LOG.d("onStartCommand begin: action=" + action + " flags=" + flags + " startId=" + startId
				+ " isRunning=" + isRunning());

		if (TransportConstants.ACTION_START_SERVICE.equals(action)) {
			setIsRunning(true);
		} else if (TransportConstants.ACTION_STOP_SERVICE.equals(action)) {
			setIsRunning(false);
		} else if (!isRunning() && sSharedPreferences.getBoolean(IS_RUNNING_KEY, false)) {
			// The service was running, but its process got killed in the meantime. Recover the
			// running state before the intent, if there is one, is handled. Note that we can not rely
			// on receiving a null intent in this case, as there may be a pending intent which is
			// delivered instead.
			LOG.i("onStartCommand: Recovering running state. action=" + action);
			setIsRunning(true);
			performInServiceHandler(new Intent(TransportConstants.ACTION_START_SERVICE), startId);
		}

		if (isRunning()) {
			// Without being a foreground service, Android 12 and higher will freeze this process,
			// and hence the connection, after some time.
			ensureForeground();
		}

		if (intent != null) {
			performInServiceHandler(intent, startId);
		}

		// If the service is not running, then do not start sticky, to prevent the service from
		// getting restarted.
		final boolean stickyStart = isRunning();
		LOG.d("onStartCommand result: stickyStart=" + stickyStart + " action=" + action);
		return stickyStart ? START_STICKY : START_NOT_STICKY;
	}

	/**
	 * Starts the given transport service if it was running, according to the persistently saved
	 * state, when its process was terminated.
	 */
	static void startIfItWasRunning(Context context, String serviceClassName) {
		if (!getServiceStatePreferences(context).getBoolean(IS_RUNNING_KEY, false)) return;

		LOG.i("startIfItWasRunning: starting " + serviceClassName);
		Intent intent = new Intent(TransportConstants.ACTION_START_SERVICE);
		intent.setClassName(context, serviceClassName);
		if (Build.VERSION.SDK_INT >= 26) {
			context.startForegroundService(intent);
		} else {
			context.startService(intent);
		}
	}

	/**
	 * Set the human readable status of the transport, e.g. "connected", which is shown in the
	 * notification of the foreground service.
	 */
	public static void setNotificationStatus(String status) {
		synchronized (NOTIFICATION_LOCK) {
			sStatus = status;
			if (sForegroundService == null) return;

			((NotificationManager) sForegroundService.getSystemService(NOTIFICATION_SERVICE))
					.notify(NOTIFICATION_ID, sForegroundService.createNotification());
		}
	}

	private void ensureForeground() {
		// Older Android versions do not require a foreground service to keep a started service, so
		// do not bother the user with a notification.
		if (Build.VERSION.SDK_INT < 26) return;

		synchronized (NOTIFICATION_LOCK) {
			if (sForegroundService == this) return;

			Notification notification = createNotification();
			if (Build.VERSION.SDK_INT >= 34) {
				startForeground(NOTIFICATION_ID, notification,
						ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
			} else {
				startForeground(NOTIFICATION_ID, notification);
			}
			sForegroundService = this;
		}
	}

	@TargetApi(26)
	private Notification createNotification() {
		PackageManager packageManager = getPackageManager();

		Notification.Builder builder = new Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
				.setSmallIcon(RTool.getDrawableId(this, "ic_stat_maxs"))
				.setContentTitle(getApplicationInfo().loadLabel(packageManager))
				.setContentText(sStatus)
				.setStyle(new Notification.BigTextStyle().bigText(sStatus))
				.setCategory(Notification.CATEGORY_SERVICE)
				.setShowWhen(false)
				.setOnlyAlertOnce(true)
				.setOngoing(true);

		Intent openMain = packageManager
				.getLaunchIntentForPackage(TransportConstants.MAIN_PACKAGE);
		if (openMain != null) {
			builder.setContentIntent(PendingIntent.getActivity(this, 0, openMain,
					PendingIntent.FLAG_IMMUTABLE));
		}

		// MAXS main knows if MAXS is supposed to be running, therefore do not simply stop the
		// transport, but ask MAXS main to do so. An older MAXS main may not support this yet.
		Intent requestStop = new Intent(TransportConstants.ACTION_REQUEST_STOP);
		requestStop.setPackage(TransportConstants.MAIN_PACKAGE);
		if (!packageManager.queryIntentServices(requestStop, 0).isEmpty()) {
			requestStop.setPackage(null);
			requestStop.setClassName(TransportConstants.MAIN_PACKAGE,
					TransportConstants.MAIN_TRANSPORT_SERVICE);
			requestStop.putExtra(GlobalConstants.EXTRA_PACKAGE, getPackageName());
			PendingIntent pendingIntent = PendingIntent.getService(this, 0, requestStop,
					PendingIntent.FLAG_IMMUTABLE);
			builder.addAction(new Notification.Action.Builder(null,
					RTool.getString(this, "transport_notification_disconnect"), pendingIntent)
							.build());
		}

		return builder.build();
	}

	private static SharedPreferences getServiceStatePreferences(Context context) {
		return context.getSharedPreferences(SHARED_PREFERENCES_NAME, Context.MODE_PRIVATE);
	}

	private static void setIsRunning(boolean isRunning) {
		sSharedPreferences.edit().putBoolean(IS_RUNNING_KEY, isRunning).apply();
		sIsRunning = isRunning;
	}

	public static boolean isRunning() {
		return sIsRunning;
	}

	protected boolean hasMessage(int what) {
		return mServiceHandler.hasMessages(what);
	}

	protected abstract void onHandleIntent(Intent intent);

	public static void requestMaxsStatusUpdate(Context context, String transportPackage) {
		Intent intent = new Intent(TransportConstants.ACTION_REQUEST_UPDATE_MAXS_STATUS);
		intent.setClassName(TransportConstants.MAIN_PACKAGE,
				TransportConstants.MAIN_TRANSPORT_SERVICE);
		intent.putExtra(GlobalConstants.EXTRA_PACKAGE, transportPackage);
		ServiceUtil.startMainService(context, intent);
	}
}
