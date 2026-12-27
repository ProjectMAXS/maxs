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

import java.net.Socket;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;
import javax.net.ssl.X509TrustManager;

import org.jivesoftware.smack.ConnectionConfiguration;
import org.minidns.dnsname.DnsName;

/**
 * A trust manager which, in addition to the checks of the system, verifies that the certificate of the
 * server belongs to the XMPP domain, using the hostname verifier of the connection configuration.
 * <p>
 * Smack's modular connection, as of Smack 4.5.0, does not do this on its own, in contrast to
 * XMPPTCPConnection.
 * </p>
 */
public class HostnameVerifyingTrustManager extends X509ExtendedTrustManager {

	private final X509TrustManager mTrustManager;

	private volatile ConnectionConfiguration mConnectionConfiguration;

	public HostnameVerifyingTrustManager() {
		// Do not use MemorizingTrustManager: It blocks until the user made a decision, but Smack's
		// modular connection invokes this from one of the few threads all its connections share.
		mTrustManager = getSystemTrustManager();
	}

	private static X509TrustManager getSystemTrustManager() {
		try {
			TrustManagerFactory trustManagerFactory = TrustManagerFactory
					.getInstance(TrustManagerFactory.getDefaultAlgorithm());
			trustManagerFactory.init((KeyStore) null);
			for (TrustManager trustManager : trustManagerFactory.getTrustManagers()) {
				if (trustManager instanceof X509TrustManager) return (X509TrustManager) trustManager;
			}
		} catch (KeyStoreException | NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
		throw new IllegalStateException("No X509TrustManager found");
	}

	/**
	 * Must be called before connecting. This can not be a parameter of the constructor, because the
	 * trust manager is required to create the configuration.
	 */
	public void setConnectionConfiguration(ConnectionConfiguration connectionConfiguration) {
		mConnectionConfiguration = connectionConfiguration;
	}

	@Override
	public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
			throws CertificateException {
		mTrustManager.checkServerTrusted(chain, authType);

		ConnectionConfiguration connectionConfiguration = mConnectionConfiguration;
		SSLSession session = engine.getHandshakeSession();
		if (connectionConfiguration == null || session == null) {
			throw new CertificateException("Unable to verify the hostname of the certificate");
		}

		HostnameVerifier hostnameVerifier = connectionConfiguration.getHostnameVerifier();
		// Certificates contain the ASCII compatible encoding of internationalized domain names.
		DnsName dnsName = connectionConfiguration.getXmppServiceDomainAsDnsNameIfPossible();
		String hostname = dnsName != null ? dnsName.ace
				: connectionConfiguration.getXMPPServiceDomain().toString();
		if (hostnameVerifier == null || !hostnameVerifier.verify(hostname, session)) {
			throw new CertificateException(
					"Hostname verification of certificate failed. Certificate does not authenticate "
							+ hostname);
		}
	}

	// The connection only uses the method above. The other ones do not allow to verify the hostname,
	// or are not required, hence do not trust anything.

	@Override
	public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket)
			throws CertificateException {
		throw new CertificateException("Not supported");
	}

	@Override
	public void checkServerTrusted(X509Certificate[] chain, String authType)
			throws CertificateException {
		throw new CertificateException("Not supported");
	}

	@Override
	public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine)
			throws CertificateException {
		throw new CertificateException("Not supported");
	}

	@Override
	public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket)
			throws CertificateException {
		throw new CertificateException("Not supported");
	}

	@Override
	public void checkClientTrusted(X509Certificate[] chain, String authType)
			throws CertificateException {
		throw new CertificateException("Not supported");
	}

	@Override
	public X509Certificate[] getAcceptedIssuers() {
		return mTrustManager.getAcceptedIssuers();
	}

}
