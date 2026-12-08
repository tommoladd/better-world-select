package com.betterworldselect;

import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.ImageUtil;
import net.runelite.http.api.worlds.WorldRegion;

/**
 * World locations as shown by the in-game and RuneLite world switchers, including the US East / US West split.
 * Flag images are the ones bundled with RuneLite's World Hopper plugin.
 */
@Slf4j
enum RegionFlag
{
	US_WEST("US West", "US-W", "flag_us_west.png"),
	US_EAST("US East", "US-E", "flag_us_east.png"),
	/** A US world whose coast isn't known (the location enum hasn't loaded yet). Not offered as a filter. */
	US("United States", "US", "flag_us.png"),
	UNITED_KINGDOM("United Kingdom", "GB", "flag_uk.png"),
	GERMANY("Germany", "DE", "flag_ger.png"),
	AUSTRALIA("Australia", "AU", "flag_aus.png"),
	BRAZIL("Brazil", "BR", "flag_br.png"),
	JAPAN("Japan", "JP", "flag_jp.png"),
	SINGAPORE("Singapore", "SG", "flag_sg.png"),
	SOUTH_AFRICA("South Africa", "ZA", "flag_za.png");

	/** Values of the world location enum that identify each US coast. */
	private static final int LOCATION_US_WEST = -73;
	private static final int LOCATION_US_EAST = -42;

	private static final String FLAG_RESOURCE_DIR = "/net/runelite/client/plugins/worldhopper/";
	private static final Map<RegionFlag, BufferedImage> IMAGES = new EnumMap<>(RegionFlag.class);
	private static boolean imagesLoaded;

	private final String label;
	private final String shortLabel;
	private final String resource;

	RegionFlag(String label, String shortLabel, String resource)
	{
		this.label = label;
		this.shortLabel = shortLabel;
		this.resource = resource;
	}

	String getLabel()
	{
		return label;
	}

	String getShortLabel()
	{
		return shortLabel;
	}

	boolean isFilterable()
	{
		return this != US;
	}

	/**
	 * Whether a world with flag {@code worldFlag} should be shown when this region is selected as a filter.
	 * US worlds of unknown coast are shown for either coast rather than hidden.
	 */
	boolean includes(RegionFlag worldFlag)
	{
		return this == worldFlag || (worldFlag == US && (this == US_WEST || this == US_EAST));
	}

	/**
	 * Flag image, or null if it couldn't be loaded (callers should fall back to {@link #getShortLabel()}).
	 * Must be called on the Swing EDT.
	 */
	BufferedImage getImage()
	{
		if (!imagesLoaded)
		{
			imagesLoaded = true;
			for (RegionFlag flag : values())
			{
				try
				{
					IMAGES.put(flag, ImageUtil.loadImageResource(RegionFlag.class, FLAG_RESOURCE_DIR + flag.resource));
				}
				catch (RuntimeException e)
				{
					log.debug("Unable to load flag image {}", flag.resource, e);
				}
			}
		}
		return IMAGES.get(this);
	}

	static RegionFlag of(WorldRegion region, int location)
	{
		if (region == null)
		{
			return null;
		}

		switch (region)
		{
			case UNITED_STATES_OF_AMERICA:
				if (location == LOCATION_US_WEST)
				{
					return US_WEST;
				}
				return location == LOCATION_US_EAST ? US_EAST : US;
			case UNITED_KINGDOM:
				return UNITED_KINGDOM;
			case GERMANY:
				return GERMANY;
			case AUSTRALIA:
				return AUSTRALIA;
			case BRAZIL:
				return BRAZIL;
			case JAPAN:
				return JAPAN;
			case SINGAPORE:
				return SINGAPORE;
			case SOUTH_AFRICA:
				return SOUTH_AFRICA;
			default:
				return null;
		}
	}
}
