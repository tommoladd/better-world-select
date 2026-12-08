package com.betterworldselect;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(BetterWorldSelectConfig.GROUP)
public interface BetterWorldSelectConfig extends Config
{
	String GROUP = "betterworldselect";
	String FAVOURITE_WORLDS_KEY = "favouriteWorlds";
	String RECENT_WORLDS_KEY = "recentWorlds";
	String SHOW_LOGIN_BUTTON_KEY = "showLoginButton";
	String WORLD_NOTES_KEY = "worldNotes";
	String WORLD_FILTERS_KEY = "worldFilters";
	String WINDOW_STYLE_KEY = "windowStyle";
	String SHOW_RECOMMENDED_TAB_KEY = "showRecommendedTab";

	@ConfigItem(
		keyName = SHOW_LOGIN_BUTTON_KEY,
		name = "Login screen button",
		description = "Draws a World selector button on the login screen background. Overrides the Login Screen plugin's custom background while enabled.",
		position = 0
	)
	default boolean showLoginButton()
	{
		return true;
	}

	@ConfigItem(
		keyName = "replaceWorldSwitcher",
		name = "Replace World Switcher button",
		description = "Opens the World selector popup instead of the game's world switcher when you click World Switcher in the logout tab",
		position = 1
	)
	default boolean replaceWorldSwitcher()
	{
		return false;
	}

	@ConfigItem(
		keyName = WINDOW_STYLE_KEY,
		name = "Style",
		description = "Visual style of the World selector popup and login screen button. Can also be changed from the palette icon in the popup.",
		position = 2
	)
	default WindowStyle windowStyle()
	{
		return WindowStyle.WARM_GOLD;
	}

	@ConfigItem(
		keyName = SHOW_RECOMMENDED_TAB_KEY,
		name = "Show Recommended tab",
		description = "Shows the Recommended tab: the quietest standard worlds in your current location and membership, fastest ping first",
		position = 3
	)
	default boolean showRecommendedTab()
	{
		return true;
	}

	@ConfigItem(
		keyName = FAVOURITE_WORLDS_KEY,
		name = "",
		description = "",
		hidden = true
	)
	default String favouriteWorlds()
	{
		return "";
	}

	@ConfigItem(
		keyName = RECENT_WORLDS_KEY,
		name = "",
		description = "",
		hidden = true
	)
	default String recentWorlds()
	{
		return "";
	}

	/** JSON object of world id to note text. */
	@ConfigItem(
		keyName = WORLD_NOTES_KEY,
		name = "",
		description = "",
		hidden = true
	)
	default String worldNotes()
	{
		return "";
	}

	/** Filters selected in the popup, remembered between sessions. See {@link WorldFilter#serialize()}. */
	@ConfigItem(
		keyName = WORLD_FILTERS_KEY,
		name = "",
		description = "",
		hidden = true
	)
	default String worldFilters()
	{
		return "";
	}
}
