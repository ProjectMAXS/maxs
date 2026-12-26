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

package org.projectmaxs.transport.xmpp.receivers;

import org.projectmaxs.shared.global.util.Log;
import org.projectmaxs.transport.xmpp.xmppservice.XMPPService;

import android.annotation.TargetApi;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/**
 * Wakes up the device to retry the connection. The delay of a Handler does not suffice for this,
 * since it does not include the time the device spends in deep sleep.
 */
public class ReconnectAlarmReceiver extends BroadcastReceiver {

	private static final Log LOG = Log.getLog();

	@TargetApi(Build.VERSION_CODES.M)
	public static void schedule(Context context, long delayMillis) {
		final AlarmManager alarmManager = getAlarmManager(context);
		final PendingIntent operation = getOperation(context);
		final long triggerAt = SystemClock.elapsedRealtime() + delayMillis;
		// Replaces the previous alarm, if there is any. The alarms do not need to be exact.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt,
					operation);
		} else {
			alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, operation);
		}
	}

	public static void cancel(Context context) {
		getAlarmManager(context).cancel(getOperation(context));
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		LOG.d("onReceive: reconnect alarm");
		XMPPService.onReconnectAlarm();
	}

	private static AlarmManager getAlarmManager(Context context) {
		return (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
	}

	private static PendingIntent getOperation(Context context) {
		return PendingIntent.getBroadcast(context, 0,
				new Intent(context, ReconnectAlarmReceiver.class),
				PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}
}
