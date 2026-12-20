package com.ayushstwt.mcphub.registry;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Looks up all addresses of a host. */
@FunctionalInterface
public interface HostResolver {

	HostResolver SYSTEM = InetAddress::getAllByName;

	InetAddress[] resolve(String host) throws UnknownHostException;

}
