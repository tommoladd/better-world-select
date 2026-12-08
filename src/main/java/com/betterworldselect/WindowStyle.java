package com.betterworldselect;

/**
 * Visual styles for the World selector. Persisted by name in config, so constants must not be renamed.
 */
public enum WindowStyle
{
	WARM_GOLD("Warm gold"),
	RUNELITE("RuneLite"),
	OLD_SCHOOL("Old School"),
	MINIMAL("Minimal");

	private final String displayName;

	WindowStyle(String displayName)
	{
		this.displayName = displayName;
	}

	@Override
	public String toString()
	{
		return displayName;
	}
}
