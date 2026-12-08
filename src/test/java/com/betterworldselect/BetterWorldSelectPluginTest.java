package com.betterworldselect;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

public class BetterWorldSelectPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(BetterWorldSelectPlugin.class);
		RuneLite.main(args);
	}
}
