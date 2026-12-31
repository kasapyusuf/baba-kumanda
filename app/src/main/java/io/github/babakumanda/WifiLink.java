package io.github.babakumanda;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URL;

/** Only the current default Wi-Fi network may carry remote commands. */
final class WifiLink implements Television.Transport {
    final Network network;
    final String local;
    final int prefix;
    private final ConnectivityManager manager;

    private WifiLink(ConnectivityManager manager, Network network, String local, int prefix) {
        this.manager = manager;
        this.network = network;
        this.local = local;
        this.prefix = prefix;
    }

    static WifiLink current(Context context) throws IOException {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        Network n = cm == null ? null : cm.getActiveNetwork();
        if (n == null) throw new IOException();
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) throw new IOException();
        LinkProperties props = cm.getLinkProperties(n);
        if (props == null) throw new IOException();
        for (LinkAddress link : props.getLinkAddresses()) {
            if (!(link.getAddress() instanceof Inet4Address)) continue;
            String ip = link.getAddress().getHostAddress();
            int bits = link.getPrefixLength();
            if (Discovery.isPrivate(ip) && bits >= 8 && bits <= 30)
                return new WifiLink(cm, n, ip, bits);
        }
        throw new IOException();
    }

    boolean accepts(String target) {
        if (!Discovery.eligible(local, prefix, target) || !network.equals(manager.getActiveNetwork()))
            return false;
        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false;
        LinkProperties props = manager.getLinkProperties(network);
        if (props == null) return false;
        boolean stillHere = false;
        for (LinkAddress link : props.getLinkAddresses()) {
            String ip = link.getAddress().getHostAddress();
            if (target.equals(ip)) return false;
            if (local.equals(ip) && prefix == link.getPrefixLength()) stillHere = true;
        }
        return stillHere;
    }

    @Override public HttpURLConnection open(URL endpoint) throws IOException {
        if (!"http".equals(endpoint.getProtocol()) || !accepts(endpoint.getHost())) throw new IOException();
        return (HttpURLConnection) network.openConnection(endpoint, Proxy.NO_PROXY);
    }

    @Override public InetAddress[] resolve(String host) throws IOException {
        if (!network.equals(manager.getActiveNetwork())) throw new IOException();
        return network.getAllByName(host);
    }
}
