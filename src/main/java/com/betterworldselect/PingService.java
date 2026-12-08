package com.betterworldselect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.plugins.worldhopper.ping.Ping;
import net.runelite.http.api.worlds.World;

/**
 * Pings worlds one at a time on a dedicated background thread, using the same ping
 * implementation as RuneLite's World Hopper. Pings only run while the selector is open.
 */
@Slf4j
@Singleton
class PingService
{
	/** Don't start another pass over every world more often than this. */
	private static final long REFRESH_INTERVAL_MS = TimeUnit.SECONDS.toMillis(60);

	private final Map<Integer, Integer> pings = new ConcurrentHashMap<>();

	private ExecutorService executor;
	private Future<?> task;
	private long lastPassStarted;

	synchronized void start()
	{
		executor = Executors.newSingleThreadExecutor(runnable ->
		{
			Thread thread = new Thread(runnable, "better-world-select-ping");
			thread.setDaemon(true);
			return thread;
		});
	}

	synchronized void stop()
	{
		cancel();
		if (executor != null)
		{
			executor.shutdownNow();
			executor = null;
		}
		pings.clear();
		lastPassStarted = 0;
	}

	/**
	 * @return round-trip time in ms, -1 if the world didn't respond, or null if not pinged yet
	 */
	Integer getPing(int worldId)
	{
		return pings.get(worldId);
	}

	/**
	 * Pings every world, current world first, calling {@code onUpdate} (from the ping thread) after each result.
	 */
	synchronized void pingAll(List<World> worlds, int currentWorldId, Runnable onUpdate)
	{
		if (executor == null || (task != null && !task.isDone())
			|| System.currentTimeMillis() - lastPassStarted < REFRESH_INTERVAL_MS)
		{
			return;
		}

		List<World> ordered = new ArrayList<>(worlds);
		ordered.sort((a, b) -> Boolean.compare(b.getId() == currentWorldId, a.getId() == currentWorldId));
		lastPassStarted = System.currentTimeMillis();

		task = executor.submit(() ->
		{
			for (World world : ordered)
			{
				if (Thread.currentThread().isInterrupted())
				{
					return;
				}
				// false = ICMP rather than TCP on non-Windows, matching World Hopper's default
				pings.put(world.getId(), Ping.ping(world, false));
				onUpdate.run();
			}
			log.debug("Finished pinging {} worlds", ordered.size());
		});
	}

	synchronized void cancel()
	{
		if (task != null && !task.isDone())
		{
			task.cancel(true);
			// Allow a fresh pass next time, since this one didn't finish
			lastPassStarted = 0;
		}
		task = null;
	}
}
