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

package org.projectmaxs.main.receivers;

import org.projectmaxs.main.ModuleRegistry;
import org.projectmaxs.main.Settings;
import org.projectmaxs.main.TransportRegistry;
import org.projectmaxs.main.util.Constants;
import org.projectmaxs.shared.global.GlobalConstants;
import org.projectmaxs.shared.global.util.Log;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

public class PackageReceiver extends BroadcastReceiver {

	private static final Log LOG = Log.getLog();

	@Override
	public void onReceive(Context context, Intent intent) {
		String action = intent.getAction();
		Uri data = intent.getData();
		String packageName = data.getEncodedSchemeSpecificPart();
		if (action.equals(android.content.Intent.ACTION_PACKAGE_ADDED)
				|| action.equals(android.content.Intent.ACTION_PACKAGE_REPLACED)) {
			onInstalledOrReplaced(context, packageName);
		} else if (action.equals(android.content.Intent.ACTION_PACKAGE_REMOVED)) {
			onRemoved(context, packageName, intent.getBooleanExtra(Intent.EXTRA_REPLACING, false));
		}
	}

	private static void onInstalledOrReplaced(Context context, String packageName) {
		LOG.d("onInstalledOrReplaced: packageName=" + packageName + " intent="
				+ GlobalConstants.ACTION_REGISTER);
		for (String receiver : Constants.COMPONENT_RECEIVERS) {
			Intent intent = new Intent(GlobalConstants.ACTION_REGISTER);
			intent.setClassName(packageName, packageName + '.' + receiver);
			context.sendBroadcast(intent);
		}
		// A new package has been installed, make sure we do a permission check
		resetPermCheckTimestamp(context);
	}

	private static void onRemoved(Context context, String packageName, boolean replacing) {
		LOG.d("onRemoved: packageName=" + packageName);
		ModuleRegistry.getInstance(context).unregisterModule(packageName);
		if (!replacing) {
			TransportRegistry.getInstance(context).unregisterTransport(packageName);
		}
		// A package has been removed, permission check results may be outdated
		resetPermCheckTimestamp(context);
	}

	private static void resetPermCheckTimestamp(Context context) {
		Settings.getInstance(context).setPermCheckTimestamp(-1);
	}
}
