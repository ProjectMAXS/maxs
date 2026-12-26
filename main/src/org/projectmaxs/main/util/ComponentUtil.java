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

package org.projectmaxs.main.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.projectmaxs.main.ModuleRegistry;
import org.projectmaxs.main.TransportRegistry;
import org.projectmaxs.shared.global.GlobalConstants;
import org.projectmaxs.shared.global.util.Log;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

/**
 * Discover the installed MAXS components, i.e., modules and transports.
 */
public class ComponentUtil {

	private static final Log LOG = Log.getLog();

	/**
	 * The modules which were already automatically requested to register.
	 */
	private static final Set<String> REQUESTED_MODULES = new HashSet<>();

	/**
	 * Request all installed components to register with MAXS main.
	 */
	public static void requestRegistration(Context context) {
		requestRegistration(context, new HashSet<String>());
	}

	/**
	 * Request all installed components which are not yet registered to register with MAXS main. This
	 * is for example the case if they got installed before MAXS main was launched for the first
	 * time, or if they could not register because of a missing permission.
	 * <p>
	 * A component may react to the request with a dialog that asks for its permissions. Since this
	 * method is called every time the main activity is shown, which includes when the user dismissed
	 * such a dialog, it does not send a request if there is no chance that the component registers.
	 * And it requests every module just once.
	 * </p>
	 */
	public static void requestRegistrationOfUnregistered(Context context) {
		Set<String> excludedPackages = new HashSet<>();
		excludedPackages.addAll(ModuleRegistry.getInstance(context).getAllModulePackages());
		excludedPackages.addAll(TransportRegistry.getInstance(context).getAllTransportPackages());

		boolean canUseModules = context.checkCallingOrSelfPermission(
				GlobalConstants.PERMISSION_USE_MODULE) == PackageManager.PERMISSION_GRANTED;
		for (ActivityInfo receiver : getComponentReceivers(context)) {
			String packageName = receiver.packageName;
			if (excludedPackages.contains(packageName)) continue;

			boolean request;
			if (packageName.startsWith(GlobalConstants.TRANSPORT_PACKAGE)) {
				request = isAllowedToUseMainAsTransport(context, packageName);
			} else {
				request = canUseModules && REQUESTED_MODULES.add(packageName);
			}
			if (!request) excludedPackages.add(packageName);
		}

		requestRegistration(context, excludedPackages);
	}

	private static boolean isAllowedToUseMainAsTransport(Context context, String packageName) {
		return context.getPackageManager().checkPermission(
				GlobalConstants.PERMISSION_USE_MAIN_AS_TRANSPORT,
				packageName) == PackageManager.PERMISSION_GRANTED;
	}

	private static void requestRegistration(Context context, Collection<String> excludedPackages) {
		for (ActivityInfo receiver : getComponentReceivers(context)) {
			if (excludedPackages.contains(receiver.packageName)) continue;

			LOG.d("requestRegistration: packageName=" + receiver.packageName);
			Intent intent = new Intent(GlobalConstants.ACTION_REGISTER);
			intent.setClassName(receiver.packageName, receiver.name);
			// Components have no launcher icon. Hence they are usually in the stopped state after
			// they got installed.
			intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
			context.sendBroadcast(intent);
		}
	}

	/**
	 * Get the package of an installed transport which the user has not yet allowed to use MAXS main.
	 * 
	 * @return the package name or <code>null</code> if there is no such transport.
	 */
	public static String getTransportWithMissingPermission(Context context) {
		for (ActivityInfo receiver : getComponentReceivers(context)) {
			if (!receiver.packageName.startsWith(GlobalConstants.TRANSPORT_PACKAGE)) continue;

			if (!isAllowedToUseMainAsTransport(context, receiver.packageName)) {
				return receiver.packageName;
			}
		}
		return null;
	}

	/**
	 * Create an intent which shows the settings of the given transport.
	 */
	public static Intent createTransportSettingsIntent(String transportPackage) {
		// Android 13 and higher ask the user to allow the notifications of an app that targets a lower
		// version only if one of its activities is started like it would be started by the launcher.
		Intent intent = new Intent(Intent.ACTION_MAIN);
		intent.addCategory(Intent.CATEGORY_LAUNCHER);
		intent.setClassName(transportPackage, transportPackage + ".activities.InfoAndSettings");
		return intent;
	}

	private static Collection<ActivityInfo> getComponentReceivers(Context context) {
		List<ResolveInfo> resolveInfos = context.getPackageManager()
				.queryBroadcastReceivers(new Intent(GlobalConstants.ACTION_REGISTER), 0);
		Collection<ActivityInfo> res = new ArrayList<>(resolveInfos.size());
		for (ResolveInfo resolveInfo : resolveInfos) {
			res.add(resolveInfo.activityInfo);
		}
		return res;
	}
}
