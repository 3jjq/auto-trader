package neko.autotrader;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Baritone's worker threads never end. Minecraft 26.2 waits for them when it is closed, and reports a crash after 15 seconds.
 * So once the game itself is done and only those threads are left, this ends the program.
 */
public final class CleanExit implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
			Thread game = Thread.currentThread();
			Thread.ofPlatform().daemon().name("Auto Trader exit").start(() -> {
				try {
					game.join();
					while (!onlyBaritoneIsLeft()) {
						Thread.sleep(100);
					}
					System.exit(0);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
		});
	}

	private static boolean onlyBaritoneIsLeft() {
		Map<Thread, StackTraceElement[]> threads = Thread.getAllStackTraces();
		// Idle workers show no sign of Baritone, but they share the pool name with the busy ones.
		Set<String> pools = threads.entrySet().stream()
				.filter(e -> Arrays.stream(e.getValue()).anyMatch(frame -> frame.getClassName().startsWith("baritone.")))
				.map(e -> pool(e.getKey())).collect(Collectors.toSet());
		return threads.keySet().stream().filter(t -> !t.isDaemon() && !t.getName().equals("DestroyJavaVM")).allMatch(t -> pools.contains(pool(t)));
	}

	private static String pool(Thread thread) {
		return thread.getName().replaceFirst("-\\d+$", "");
	}
}
