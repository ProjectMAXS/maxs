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

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class ServiceUtil {

	private static final Log LOG = Log.getLog();

	/**
	 * Start a service of MAXS main. The components of MAXS are separate apps, hence MAXS main may
	 * not be installed, or the user may not have granted, or may have revoked, the permission to use
	 * it. This must not terminate the calling component.
	 *
	 * @return <code>true</code> if the intent was delivered to MAXS main.
	 */
	public static boolean startMainService(Context context, Intent intent) {
		return startMainService(context, intent, false);
	}

	/**
	 * Like {@link #startMainService(Context, Intent)}, but promises that the service puts itself
	 * into the foreground, if the Android version supports this.
	 */
	public static boolean startMainForegroundService(Context context, Intent intent) {
		return startMainService(context, intent, true);
	}

	private static boolean startMainService(Context context, Intent intent, boolean foreground) {
		ComponentName componentName;
		try {
			if (foreground && Build.VERSION.SDK_INT >= 26) {
				componentName = context.startForegroundService(intent);
			} else {
				componentName = context.startService(intent);
			}
		} catch (SecurityException e) {
			LOG.e("Missing the permission to use MAXS main, could not deliver " + intent, e);
			return false;
		}
		if (componentName == null) {
			LOG.w("Could not find or start the MAXS main service for " + intent);
			return false;
		}
		return true;
	}
}
