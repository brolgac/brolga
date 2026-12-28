package java.net;

import java.util.Objects;

/** An address of a {@link NetworkInterface}, with its prefix length and broadcast address. */
public final class InterfaceAddress {
    private final InetAddress address;
    private final InetAddress broadcast;
    private final short prefix;

    InterfaceAddress(InetAddress address, InetAddress broadcast, int prefix) {
        this.address = address;
        this.broadcast = broadcast;
        this.prefix = (short) prefix;
    }

    public InetAddress getAddress() {
        return address;
    }

    public InetAddress getBroadcast() {
        return broadcast;
    }

    public short getNetworkPrefixLength() {
        return prefix;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof InterfaceAddress other && prefix == other.prefix
                && address.equals(other.address) && Objects.equals(broadcast, other.broadcast);
    }

    /** The sum of the three, as the JVM gives it (fixture `NetworkInterfaces`). */
    @Override
    public int hashCode() {
        return address.hashCode() + Objects.hashCode(broadcast) + prefix;
    }

    @Override
    public String toString() {
        return address + "/" + prefix + " [" + broadcast + "]";
    }
}
