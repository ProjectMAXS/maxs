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

package org.projectmaxs.transport.xmpp.util;

import org.jivesoftware.smack.AbstractXMPPConnection;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.XMPPConnection;
import org.jivesoftware.smack.c2s.ModularXmppClientToServerConnection;
import org.jivesoftware.smack.c2s.ModularXmppClientToServerConnectionConfiguration;
import org.jivesoftware.smack.tcp.XMPPTCPConnection;
import org.jivesoftware.smack.tcp.XMPPTCPConnectionConfiguration;

public class XMPPConnectionUtil {

	/**
	 * Create a connection of the type the given configuration is for.
	 */
	public static AbstractXMPPConnection createConnection(ConnectionConfiguration configuration) {
		if (configuration instanceof ModularXmppClientToServerConnectionConfiguration) {
			return new ModularXmppClientToServerConnection(
					(ModularXmppClientToServerConnectionConfiguration) configuration);
		}
		return new XMPPTCPConnection((XMPPTCPConnectionConfiguration) configuration);
	}

	/**
	 * Check if the connection is currently disconnected, but may be resumed by means of XEP-198:
	 * Stream Management, which only XMPPTCPConnection supports.
	 */
	public static boolean isDisconnectedButSmResumptionPossible(XMPPConnection connection) {
		return connection instanceof XMPPTCPConnection
				&& ((XMPPTCPConnection) connection).isDisconnectedButSmResumptionPossible();
	}

}
