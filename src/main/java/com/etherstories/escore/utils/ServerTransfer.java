package com.etherstories.escore.utils;

import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 1.20.5+ 客户端 transfer 包：把玩家直接交给另一个服务器，不依赖 Bungee/Velocity 代理。
 *
 * <p>优先走 Paper 的 {@link Player#transfer(String, int)}；Arclight 运行时若没有实现该方法，
 * 退回 NMS 反射发送 {@code ClientboundTransferPacket}。两条路都失败时返回可读错误。
 */
public final class ServerTransfer {
    private ServerTransfer() {}

    public record Address(String host, int port) {}

    /** 解析 host:port / [ipv6]:port；没有端口时默认 25565。 */
    public static Address parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        if (s.startsWith("mc://")) s = s.substring(5);
        String host;
        int port = 25565;
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            if (end <= 1) return null;
            host = s.substring(1, end);
            if (s.length() > end + 1) {
                if (s.charAt(end + 1) != ':') return null;
                Integer p = parsePort(s.substring(end + 2));
                if (p == null) return null;
                port = p;
            }
        } else {
            int idx = s.lastIndexOf(':');
            if (idx > 0 && s.indexOf(':') == idx) {
                host = s.substring(0, idx);
                Integer p = parsePort(s.substring(idx + 1));
                if (p == null) return null;
                port = p;
            } else {
                host = s;
            }
        }
        host = host.trim();
        if (host.isEmpty() || host.length() > 255) return null;
        return new Address(host, port);
    }

    private static Integer parsePort(String s) {
        try {
            int p = Integer.parseInt(s.trim());
            return p >= 1 && p <= 65535 ? p : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** @return null 表示已发送，否则为错误信息。 */
    public static String transfer(Player player, String rawAddress) {
        Address address = parse(rawAddress);
        if (address == null) return "服务器地址格式无效";
        try {
            player.transfer(address.host(), address.port());
            return null;
        } catch (Throwable paperFailure) {
            try {
                sendNms(player, address.host(), address.port());
                return null;
            } catch (Throwable nmsFailure) {
                return "跳转失败: " + nmsFailure.getClass().getSimpleName();
            }
        }
    }

    private static void sendNms(Player player, String host, int port) throws Exception {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        Object connection = findConnection(handle);
        Class<?> packetClass = Class.forName("net.minecraft.network.protocol.common.ClientboundTransferPacket");
        Object packet = packetClass.getConstructor(String.class, int.class).newInstance(host, port);
        Method send = null;
        for (Method m : connection.getClass().getMethods()) {
            if (!m.getName().equals("send") || m.getParameterCount() != 1) continue;
            if (m.getParameterTypes()[0].isInstance(packet)) {
                send = m;
                break;
            }
        }
        if (send == null) throw new NoSuchMethodException("connection.send(Packet)");
        send.invoke(connection, packet);
    }

    private static Object findConnection(Object handle) throws Exception {
        for (Class<?> c = handle.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType().getSimpleName().contains("PacketListener")
                        || f.getType().getSimpleName().contains("Connection")) {
                    try {
                        f.setAccessible(true);
                        Object value = f.get(handle);
                        if (value != null) return value;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        throw new NoSuchFieldException("ServerPlayer connection");
    }
}
