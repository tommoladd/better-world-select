package com.betterworldselect;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldType;

/**
 * Membership, safety and region filters. Within each group, selecting nothing (or everything) shows all worlds.
 */
final class WorldFilter
{
	private static final String MEMBERS = "members";
	private static final String FREE = "free";
	private static final String SAFE = "safe";
	private static final String PVP = "pvp";

	boolean members;
	boolean free;
	boolean safe;
	boolean pvp;
	final Set<RegionFlag> regions = EnumSet.noneOf(RegionFlag.class);

	boolean isActive()
	{
		return members != free || safe != pvp || !regions.isEmpty();
	}

	boolean matches(World world, RegionFlag flag)
	{
		boolean isMembers = world.getTypes().contains(WorldType.MEMBERS);
		if (members != free && members != isMembers)
		{
			return false;
		}

		boolean dangerous = isDangerous(world);
		if (safe != pvp && pvp != dangerous)
		{
			return false;
		}

		if (!regions.isEmpty())
		{
			if (flag == null)
			{
				return false;
			}
			for (RegionFlag region : regions)
			{
				if (region.includes(flag))
				{
					return true;
				}
			}
			return false;
		}
		return true;
	}

	static boolean isDangerous(World world)
	{
		Set<WorldType> types = world.getTypes();
		return types.contains(WorldType.PVP) || types.contains(WorldType.HIGH_RISK)
			|| types.contains(WorldType.DEADMAN) || types.contains(WorldType.BOUNTY);
	}

	String serialize()
	{
		List<String> parts = new ArrayList<>();
		if (members)
		{
			parts.add(MEMBERS);
		}
		if (free)
		{
			parts.add(FREE);
		}
		if (safe)
		{
			parts.add(SAFE);
		}
		if (pvp)
		{
			parts.add(PVP);
		}
		regions.forEach(r -> parts.add(r.name()));
		return String.join(",", parts);
	}

	static WorldFilter parse(String value)
	{
		WorldFilter filter = new WorldFilter();
		if (value == null || value.isEmpty())
		{
			return filter;
		}

		for (String part : value.split(","))
		{
			switch (part.trim())
			{
				case MEMBERS:
					filter.members = true;
					break;
				case FREE:
					filter.free = true;
					break;
				case SAFE:
					filter.safe = true;
					break;
				case PVP:
					filter.pvp = true;
					break;
				default:
					try
					{
						RegionFlag flag = RegionFlag.valueOf(part.trim());
						if (flag.isFilterable())
						{
							filter.regions.add(flag);
						}
					}
					catch (IllegalArgumentException ignored)
					{
						// Unknown entry from an older version; drop it
					}
			}
		}
		return filter;
	}
}
