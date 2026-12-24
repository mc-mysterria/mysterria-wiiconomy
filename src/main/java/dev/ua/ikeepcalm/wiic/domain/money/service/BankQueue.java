package dev.ua.ikeepcalm.wiic.domain.money.service;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Lets one money change through at a time, for every plugin. iConomyUnlocked reads a balance, checks it and writes it
 * back in separate steps, each on a fresh copy of the account, so two payments at the same moment could both spend the
 * same coppets. This stands in front of it as the server's economy and holds a lock for each call.
 */
public final class BankQueue implements InvocationHandler {

    private static final ReentrantLock LOCK = new ReentrantLock(true);

    private final Class<?> type;
    private volatile Object bank;

    private BankQueue(Class<?> type) {
        this.type = type;
    }

    /** Call it in onLoad: other plugins pick their economy when they are enabled. */
    public static void register(Plugin plugin) {
        register(plugin, net.milkbowl.vault.economy.Economy.class);
        register(plugin, net.milkbowl.vault2.economy.Economy.class);
    }

    private static <T> void register(Plugin plugin, Class<T> type) {
        Bukkit.getServicesManager().register(type, inFrontOf(type, null), plugin, ServicePriority.Highest);
    }

    /** @param bank null to look for iConomyUnlocked's on the first call */
    static <T> T inFrontOf(Class<T> type, T bank) {
        BankQueue queue = new BankQueue(type);
        queue.bank = bank;
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, queue));
    }

    /** Runs {@code read} while no money moves. */
    public static <T> T still(Supplier<T> read) {
        LOCK.lock();
        try {
            return read.get();
        } finally {
            LOCK.unlock();
        }
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> "BankQueue of " + type.getName();
            };
        }
        Object target = bank();
        if (target == null) {
            if (method.getName().equals("isEnabled")) return false;
            throw new IllegalStateException("iConomyUnlocked is not running");
        }
        LOCK.lock();
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        } finally {
            LOCK.unlock();
        }
    }

    private Object bank() {
        Object known = bank;
        if (known != null) return known;
        for (RegisteredServiceProvider<?> entry : Bukkit.getServicesManager().getRegistrations(type)) {
            if (entry.getPlugin().getName().equals("iConomyUnlocked")) return bank = entry.getProvider();
        }
        return null;
    }
}
