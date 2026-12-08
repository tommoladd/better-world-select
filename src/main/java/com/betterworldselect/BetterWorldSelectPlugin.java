package com.betterworldselect;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.inject.Provides;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.GameState;
import net.runelite.api.HitsplatID;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.WorldsFetch;
import net.runelite.client.game.WorldService;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.WorldUtil;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldResult;

@Slf4j
@PluginDescriptor(
	name = "Better World Select",
	description = "Adds a World selector button to the login screen that opens a searchable, filterable world list",
	tags = {"world", "select", "hop", "login", "switcher"}
)
public class BetterWorldSelectPlugin extends Plugin
{
	private static final int MAX_RECENT_WORLDS = 10;
	/** Client ticks to wait for the cache to deliver the login artwork before giving up. */
	private static final int MAX_BACKGROUND_LOAD_ATTEMPTS = 150;
	/** Game ticks to wait for the world switcher to open before abandoning a hop. */
	private static final int MAX_HOP_WAIT_TICKS = 5;
	/** Cache enum mapping world id to location, as used by the World Hopper plugin. No gameval constant exists for it. */
	private static final int WORLD_LOCATION_ENUM = 4992;
	private static final int MAX_NOTE_LENGTH = 80;
	/** The game's 10 second post-combat hop restriction, plus a game tick of margin. */
	private static final long COMBAT_HOP_DELAY_MS = 10_600;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private MouseManager mouseManager;

	@Inject
	private WorldService worldService;

	@Inject
	private ConfigManager configManager;

	@Inject
	private BetterWorldSelectConfig config;

	@Inject
	private LoginButtonRenderer loginButtonRenderer;

	@Inject
	private PingService pingService;

	@Inject
	private Gson gson;

	/** Only touched on the client thread. */
	private boolean loginBackgroundApplied;

	/** World to hop to once the game's world switcher has opened. Only touched on the client thread. */
	private net.runelite.api.World pendingHop;
	private int pendingHopTicks;
	private int lastRecordedWorld;
	/** Wall-clock time of the last combat hitsplat, or 0. Written on the client thread, read from the EDT. */
	private volatile long lastCombatMillis;

	/** World id to location (used for the US East / US West split). Replaced wholesale, read from any thread. */
	private volatile Map<Integer, Integer> worldLocations = Collections.emptyMap();

	/** Only touched on the Swing EDT. */
	private WorldSelectorWindow window;

	private final MouseAdapter loginButtonListener = new MouseAdapter()
	{
		@Override
		public MouseEvent mousePressed(MouseEvent e)
		{
			if (isOverLoginButton(e))
			{
				e.consume();
				if (SwingUtilities.isLeftMouseButton(e))
				{
					SwingUtilities.invokeLater(BetterWorldSelectPlugin.this::openWindow);
				}
			}
			return e;
		}

		@Override
		public MouseEvent mouseReleased(MouseEvent e)
		{
			if (isOverLoginButton(e))
			{
				e.consume();
			}
			return e;
		}

		@Override
		public MouseEvent mouseClicked(MouseEvent e)
		{
			if (isOverLoginButton(e))
			{
				e.consume();
			}
			return e;
		}
	};

	@Override
	protected void startUp()
	{
		mouseManager.registerMouseListener(loginButtonListener);
		pingService.start();
		updateLoginBackground();
		loadWorldLocations();
	}

	@Override
	protected void shutDown()
	{
		mouseManager.unregisterMouseListener(loginButtonListener);
		pingService.stop();
		pendingHop = null;
		lastRecordedWorld = 0;
		lastCombatMillis = 0;
		worldLocations = Collections.emptyMap();
		clientThread.invoke(this::restoreLoginBackground);
		SwingUtilities.invokeLater(() ->
		{
			if (window != null)
			{
				window.destroy();
				window = null;
			}
		});
	}

	@Provides
	BetterWorldSelectConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(BetterWorldSelectConfig.class);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!BetterWorldSelectConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}

		switch (event.getKey())
		{
			case BetterWorldSelectConfig.SHOW_LOGIN_BUTTON_KEY:
				updateLoginBackground();
				break;
			case BetterWorldSelectConfig.WINDOW_STYLE_KEY:
				// The login button is drawn in the selected style too
				updateLoginBackground();
				SwingUtilities.invokeLater(this::rebuildWindow);
				break;
			case BetterWorldSelectConfig.SHOW_RECOMMENDED_TAB_KEY:
				SwingUtilities.invokeLater(this::rebuildWindow);
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();
		// Not LOGGED_IN: the game passes through LOADING -> LOGGED_IN on every map region change
		if (state == GameState.LOGGING_IN || state == GameState.HOPPING || state == GameState.CONNECTION_LOST)
		{
			SwingUtilities.invokeLater(this::closeWindow);
		}

		if (state != GameState.LOGGED_IN)
		{
			pendingHop = null;
			lastCombatMillis = 0;
		}

		if (state == GameState.LOGGED_IN && client.getWorld() != lastRecordedWorld)
		{
			lastRecordedWorld = client.getWorld();
			addRecentWorld(lastRecordedWorld);
		}

		// Retry on each return to the login screen in case the artwork couldn't be loaded earlier
		if (state == GameState.LOGIN_SCREEN && config.showLoginButton() && !loginBackgroundApplied)
		{
			updateLoginBackground();
		}
	}

	@Subscribe
	public void onWorldsFetch(WorldsFetch event)
	{
		loadWorldLocations();
		refreshWindowIfVisible();
	}

	private void refreshWindowIfVisible()
	{
		SwingUtilities.invokeLater(() ->
		{
			if (window != null && window.isVisible())
			{
				window.refresh();
			}
		});
	}

	/**
	 * The world list API only says "United States"; the game's world location enum says which coast.
	 */
	private void loadWorldLocations()
	{
		clientThread.invoke(() ->
		{
			// Enums come from the cache, which isn't readable before the login screen
			if (client.getGameState().getState() < GameState.LOGIN_SCREEN.getState())
			{
				return false;
			}

			WorldResult result = worldService.getWorlds();
			if (result == null || result.getWorlds() == null)
			{
				// onWorldsFetch will call this again once the list arrives
				return true;
			}

			EnumComposition locations = client.getEnum(WORLD_LOCATION_ENUM);
			if (locations == null)
			{
				return true;
			}

			Map<Integer, Integer> loaded = new HashMap<>();
			for (World world : result.getWorlds())
			{
				loaded.put(world.getId(), locations.getIntValue(world.getId()));
			}
			worldLocations = loaded;
			refreshWindowIfVisible();
			return true;
		});
	}

	// ---- Login screen background -------------------------------------------------------------

	private void updateLoginBackground()
	{
		int[] attempts = {0};
		clientThread.invoke(() ->
		{
			if (!config.showLoginButton())
			{
				restoreLoginBackground();
				return true;
			}

			// The cache isn't readable until the client reaches the login screen; returning false retries next tick
			if (client.getGameState().getState() < GameState.LOGIN_SCREEN.getState())
			{
				return false;
			}

			boolean finalAttempt = ++attempts[0] >= MAX_BACKGROUND_LOAD_ATTEMPTS;
			if (!loginButtonRenderer.loadDefaultBackground(client, finalAttempt))
			{
				return false;
			}

			if (!loginButtonRenderer.hasDefaultBackground())
			{
				// Never replace the game's artwork with something worse; leave the login screen untouched
				log.debug("Default login background unavailable after {} attempts; not drawing the login button", attempts[0]);
				return true;
			}

			client.setLoginScreen(loginButtonRenderer.createBackground(client, Style.of(config.windowStyle())));
			loginBackgroundApplied = true;
			return true;
		});
	}

	private void restoreLoginBackground()
	{
		if (loginBackgroundApplied)
		{
			client.setLoginScreen(null);
			loginBackgroundApplied = false;
		}
	}

	private boolean isOverLoginButton(MouseEvent e)
	{
		if (!loginBackgroundApplied)
		{
			return false;
		}

		GameState state = client.getGameState();
		if (state != GameState.LOGIN_SCREEN && state != GameState.LOGIN_SCREEN_AUTHENTICATOR)
		{
			return false;
		}

		Rectangle bounds = LoginButtonRenderer.buttonBounds(client.getCanvasWidth());
		return bounds.contains(e.getPoint());
	}

	// ---- Window ------------------------------------------------------------------------------

	private void openWindow()
	{
		if (window == null)
		{
			Window owner = SwingUtilities.getWindowAncestor(client.getCanvas());
			window = new WorldSelectorWindow(owner, this, Style.of(config.windowStyle()), config.showRecommendedTab());
		}
		window.open(client.getCanvas());
	}

	/**
	 * Recreates the window so a new style or tab setting takes effect, keeping its position and view if it was open.
	 */
	private void rebuildWindow()
	{
		if (window == null)
		{
			return;
		}

		boolean wasVisible = window.isVisible();
		WorldSelectorWindow.ViewState state = window.captureState();
		window.close();
		window.destroy();
		window = null;

		if (wasVisible)
		{
			openWindow();
			window.restoreState(state);
		}
	}

	WindowStyle getWindowStyle()
	{
		return config.windowStyle();
	}

	void setWindowStyle(WindowStyle style)
	{
		configManager.setConfiguration(BetterWorldSelectConfig.GROUP, BetterWorldSelectConfig.WINDOW_STYLE_KEY, style);
	}

	private void closeWindow()
	{
		if (window != null)
		{
			window.close();
		}
	}

	// ---- Accessors used by the window --------------------------------------------------------

	WorldResult getWorldResult()
	{
		return worldService.getWorlds();
	}

	int getCurrentWorldId()
	{
		return client.getWorld();
	}

	Set<Integer> getFavouriteWorlds()
	{
		return parseWorldIds(config.favouriteWorlds());
	}

	List<Integer> getRecentWorlds()
	{
		return new ArrayList<>(parseWorldIds(config.recentWorlds()));
	}

	RegionFlag getRegionFlag(World world)
	{
		Integer location = worldLocations.get(world.getId());
		return RegionFlag.of(world.getRegion(), location != null ? location : 0);
	}

	Map<Integer, String> getWorldNotes()
	{
		String json = config.worldNotes();
		if (json == null || json.isEmpty())
		{
			return new HashMap<>();
		}

		Map<Integer, String> notes = new HashMap<>();
		try
		{
			JsonObject object = gson.fromJson(json, JsonObject.class);
			if (object != null)
			{
				for (Map.Entry<String, JsonElement> entry : object.entrySet())
				{
					if (entry.getValue().isJsonPrimitive())
					{
						notes.put(Integer.parseInt(entry.getKey()), entry.getValue().getAsString());
					}
				}
			}
		}
		catch (JsonParseException | NumberFormatException e)
		{
			log.debug("Discarding unreadable world notes", e);
		}
		return notes;
	}

	/**
	 * Sets or, when {@code note} is blank, removes the note for a world.
	 */
	void setWorldNote(int worldId, String note)
	{
		Map<Integer, String> notes = getWorldNotes();
		String trimmed = note == null ? "" : note.trim();
		if (trimmed.isEmpty())
		{
			notes.remove(worldId);
		}
		else
		{
			notes.put(worldId, trimmed.length() > MAX_NOTE_LENGTH ? trimmed.substring(0, MAX_NOTE_LENGTH) : trimmed);
		}
		JsonObject object = new JsonObject();
		notes.forEach((id, text) -> object.addProperty(String.valueOf(id), text));
		configManager.setConfiguration(BetterWorldSelectConfig.GROUP, BetterWorldSelectConfig.WORLD_NOTES_KEY, gson.toJson(object));
	}

	WorldFilter getWorldFilter()
	{
		return WorldFilter.parse(config.worldFilters());
	}

	void saveWorldFilter(WorldFilter filter)
	{
		configManager.setConfiguration(BetterWorldSelectConfig.GROUP, BetterWorldSelectConfig.WORLD_FILTERS_KEY, filter.serialize());
	}

	Integer getPing(int worldId)
	{
		return pingService.getPing(worldId);
	}

	/**
	 * Starts a background pass pinging every world, unless one ran recently. {@code onUpdate} runs on the ping thread.
	 */
	void startPinging(Runnable onUpdate)
	{
		WorldResult result = worldService.getWorlds();
		if (result != null && result.getWorlds() != null)
		{
			pingService.pingAll(result.getWorlds(), client.getWorld(), onUpdate);
		}
	}

	void stopPinging()
	{
		pingService.cancel();
	}

	void toggleFavourite(int worldId)
	{
		Set<Integer> favourites = getFavouriteWorlds();
		if (!favourites.remove(worldId))
		{
			favourites.add(worldId);
		}
		configManager.setConfiguration(BetterWorldSelectConfig.GROUP, BetterWorldSelectConfig.FAVOURITE_WORLDS_KEY, joinWorldIds(favourites));
	}

	/**
	 * On the login screen, sets the world the client will log in to. In game, hops to the world.
	 */
	void switchWorld(World world)
	{
		clientThread.invoke(() ->
		{
			net.runelite.api.World rsWorld = client.createWorld();
			rsWorld.setActivity(world.getActivity());
			rsWorld.setAddress(world.getAddress());
			rsWorld.setId(world.getId());
			rsWorld.setPlayerCount(world.getPlayers());
			rsWorld.setLocation(world.getRegion() != null ? world.getRegion().getId() : 0);
			rsWorld.setTypes(WorldUtil.toWorldTypes(world.getTypes()));

			GameState state = client.getGameState();
			if (state == GameState.LOGIN_SCREEN || state == GameState.LOGIN_SCREEN_AUTHENTICATOR)
			{
				client.changeWorld(rsWorld);
				log.debug("Changed login world to {}", world.getId());
			}
			else if (state == GameState.LOGGED_IN)
			{
				hopToWorld(rsWorld);
			}
			else
			{
				log.debug("Ignoring world switch to {} in game state {}", world.getId(), state);
			}
		});
	}

	/**
	 * The game only accepts a hop while its world switcher is loaded, so open it first if needed
	 * and finish the hop on a later tick. This mirrors the core World Hopper plugin.
	 */
	private void hopToWorld(net.runelite.api.World rsWorld)
	{
		if (client.getWidget(InterfaceID.Worldswitcher.BUTTONS) == null)
		{
			client.openWorldHopper();
			pendingHop = rsWorld;
			pendingHopTicks = 0;
			return;
		}

		pendingHop = null;
		client.hopToWorld(rsWorld);
		log.debug("Hopping to world {}", rsWorld.getId());
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (pendingHop == null)
		{
			return;
		}

		if (client.getWidget(InterfaceID.Worldswitcher.BUTTONS) != null)
		{
			hopToWorld(pendingHop);
		}
		else if (++pendingHopTicks >= MAX_HOP_WAIT_TICKS)
		{
			log.debug("World switcher did not open; abandoning hop to {}", pendingHop.getId());
			pendingHop = null;
		}
	}

	/**
	 * The game refuses to hop until 10 seconds after combat; track the last hit dealt or received
	 * so the selector can show that up front. Damage-over-time and other non-combat splats are ignored.
	 */
	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event)
	{
		if (client.getGameState() != GameState.LOGGED_IN || isNonCombatHitsplat(event.getHitsplat().getHitsplatType()))
		{
			return;
		}

		boolean onLocalPlayer = event.getActor() != null && event.getActor() == client.getLocalPlayer();
		if (onLocalPlayer || event.getHitsplat().isMine())
		{
			lastCombatMillis = System.currentTimeMillis();
		}
	}

	private static boolean isNonCombatHitsplat(int type)
	{
		switch (type)
		{
			case HitsplatID.POISON:
			case HitsplatID.VENOM:
			case HitsplatID.DISEASE:
			case HitsplatID.DISEASE_BLOCKED:
			case HitsplatID.HEAL:
			case HitsplatID.PRAYER_DRAIN:
			case HitsplatID.SANITY_DRAIN:
			case HitsplatID.SANITY_RESTORE:
			case HitsplatID.BLEED:
			case HitsplatID.BURN:
			case HitsplatID.DOOM:
			case HitsplatID.CORRUPTION:
				return true;
			default:
				return false;
		}
	}

	/**
	 * Time left before the game will allow a world hop, or 0 if hopping is allowed. Safe to call from any thread.
	 */
	long getCombatCooldownRemainingMs()
	{
		if (lastCombatMillis == 0 || client.getGameState() != GameState.LOGGED_IN)
		{
			return 0;
		}
		return Math.max(0, lastCombatMillis + COMBAT_HOP_DELAY_MS - System.currentTimeMillis());
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event)
	{
		if (config.replaceWorldSwitcher() && event.getParam1() == InterfaceID.Logout.WORLD_SWITCHER)
		{
			// Only stops the click reaching the game; nothing extra is sent to the server
			event.consume();
			SwingUtilities.invokeLater(this::openWindow);
		}
	}

	private void addRecentWorld(int worldId)
	{
		if (worldId <= 0)
		{
			return;
		}

		List<Integer> recent = getRecentWorlds();
		recent.remove(Integer.valueOf(worldId));
		recent.add(0, worldId);
		List<Integer> trimmed = recent.subList(0, Math.min(recent.size(), MAX_RECENT_WORLDS));
		configManager.setConfiguration(BetterWorldSelectConfig.GROUP, BetterWorldSelectConfig.RECENT_WORLDS_KEY, joinWorldIds(trimmed));
	}

	private static Set<Integer> parseWorldIds(String value)
	{
		if (value == null || value.isEmpty())
		{
			return new LinkedHashSet<>();
		}

		Set<Integer> ids = new LinkedHashSet<>();
		for (String part : value.split(","))
		{
			try
			{
				ids.add(Integer.parseInt(part.trim()));
			}
			catch (NumberFormatException ignored)
			{
				// Skip malformed entries rather than discarding the whole list
			}
		}
		return ids;
	}

	private static String joinWorldIds(Iterable<Integer> ids)
	{
		List<String> parts = new ArrayList<>();
		ids.forEach(id -> parts.add(String.valueOf(id)));
		return String.join(",", parts);
	}

	static List<World> worldsOrEmpty(WorldResult result)
	{
		if (result == null || result.getWorlds() == null)
		{
			return Collections.emptyList();
		}
		return new ArrayList<>(result.getWorlds());
	}
}
