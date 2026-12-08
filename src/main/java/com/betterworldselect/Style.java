package com.betterworldselect;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextAttribute;
import java.util.Map;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * Everything that differs between {@link WindowStyle}s: palette, typography and shape.
 * Instances are built once by {@link #of(WindowStyle)} and treated as immutable.
 */
final class Style
{
	enum RowStyle
	{
		/** Separate rounded cards with gaps between them. */
		CARD,
		/** Full-width table rows, optionally divided by hairlines. */
		TABLE
	}

	enum TabStyle
	{
		/** Filled background behind the active tab. */
		PILL,
		/** Accent underline beneath the active tab. */
		UNDERLINE
	}

	enum ButtonStyle
	{
		FILLED,
		/** Raised stone button like the game's own interfaces. */
		BEVEL
	}

	// Surfaces
	Color background;
	Color surface;
	Color inputBackground;
	Color row;
	/** Alternate row colour for striped tables, or null. */
	Color rowAlt;
	Color rowHover;
	Color rowSelected;
	/** Left edge marker on the selected row, or null for none. */
	Color selectionBar;
	Color border;
	Color focusBorder;
	Color divider;
	Color bevelLight;
	Color bevelDark;

	// Text
	Color text;
	Color textMuted;
	Color textDim;
	Color title;
	Color label;
	Color accent;
	Color accentMuted;
	Color members;
	Color free;
	Color note;
	Color activity;
	Color star;
	Color danger;

	// Controls
	Color tabSelected;
	Color tabSelectedText;
	Color chipSelected;
	Color chipSelectedBorder;
	Color chipSelectedText;
	Color button;
	Color buttonHover;
	Color buttonText;
	Color buttonDisabled;
	Color buttonDisabledText;
	Color combatBackground;

	// Data
	Color barTrack;
	Color good;
	Color warning;
	Color bad;

	// Typography
	Font titleFont;
	Font cardTitleFont;
	Font worldFont;
	Font bodyFont;
	Font labelFont;
	Font smallFont;
	Font noteFont;
	Font buttonFont;
	boolean antialiasText;
	boolean textShadow;
	boolean uppercaseLabels;

	// Shape and density
	RowStyle rowStyle;
	TabStyle tabStyle;
	ButtonStyle buttonStyle;
	boolean rowDividers;
	int arc;
	int rowHeight;
	int rowGap;
	int padding;
	int sectionGap;
	int barHeight;
	int barMaxWidth;
	int tabHeight;
	int buttonWidth;
	int buttonHeight;
	int cardHeight;

	private Style()
	{
	}

	void applyHints(Graphics2D g)
	{
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		// The RuneScape fonts are pixel fonts and look blurry when antialiased
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, antialiasText
			? RenderingHints.VALUE_TEXT_ANTIALIAS_ON : RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
	}

	void drawText(Graphics2D g, String value, int x, int y, Color color)
	{
		if (textShadow)
		{
			g.setColor(Color.BLACK);
			g.drawString(value, x + 1, y + 1);
		}
		g.setColor(color);
		g.drawString(value, x, y);
	}

	String label(String value)
	{
		return uppercaseLabels ? value.toUpperCase() : value;
	}

	Color pingColor(int ping)
	{
		if (ping < 100)
		{
			return good;
		}
		return ping < 200 ? warning : bad;
	}

	Color populationColor(int players)
	{
		if (players >= 1000)
		{
			return bad;
		}
		return players >= 500 ? warning : good;
	}

	/**
	 * Raised (or, when {@code inset}, sunken) bevel around a rectangle, as used by the game's interfaces.
	 */
	void paintBevel(Graphics2D g, int x, int y, int width, int height, boolean inset)
	{
		g.setColor(border);
		g.drawRect(x, y, width - 1, height - 1);
		g.setColor(inset ? bevelDark : bevelLight);
		g.drawLine(x + 1, y + 1, x + width - 2, y + 1);
		g.drawLine(x + 1, y + 1, x + 1, y + height - 2);
		g.setColor(inset ? bevelLight : bevelDark);
		g.drawLine(x + 1, y + height - 2, x + width - 2, y + height - 2);
		g.drawLine(x + width - 2, y + 1, x + width - 2, y + height - 2);
	}

	Shape roundRect(float x, float y, float width, float height)
	{
		return new java.awt.geom.RoundRectangle2D.Float(x, y, width, height, arc, arc);
	}

	static Style of(WindowStyle style)
	{
		switch (style)
		{
			case RUNELITE:
				return runeLite();
			case OLD_SCHOOL:
				return oldSchool();
			case MINIMAL:
				return minimal();
			case WARM_GOLD:
			default:
				return warmGold();
		}
	}

	private static Font sans(int weight, int size)
	{
		// Unknown families fall back to the logical "Dialog" font, so this is safe on every OS
		return new Font("Segoe UI", weight, size);
	}

	/** Small uppercase labels need extra letter spacing to stay legible. */
	private static Font tracked(Font font)
	{
		return font.deriveFont(Map.of(TextAttribute.TRACKING, 0.06f));
	}

	/** The original design, with a consistent type scale. */
	private static Style warmGold()
	{
		Style s = new Style();
		s.background = new Color(0x1f1d19);
		s.surface = new Color(0x2b2720);
		s.inputBackground = new Color(0x1b1916);
		s.row = new Color(0x26231e);
		s.rowHover = new Color(0x2f2b24);
		s.rowSelected = new Color(0x3d3224);
		s.border = new Color(0x4a4030);
		s.focusBorder = new Color(0xb89656);
		s.divider = new Color(0x3a3328);
		s.bevelLight = s.border;
		s.bevelDark = s.border;

		s.text = new Color(0xe8e3d9);
		s.textMuted = new Color(0xb3ab9c);
		s.textDim = new Color(0x857d70);
		s.title = new Color(0xe3c07a);
		s.label = s.textMuted;
		s.accent = new Color(0xe3c07a);
		s.accentMuted = new Color(0xc2a263);
		s.members = new Color(0xe3c07a);
		s.free = s.text;
		s.note = new Color(0xc2a263);
		s.activity = s.text;
		s.star = new Color(0xe3c07a);
		s.danger = new Color(0xe08a74);

		s.tabSelected = new Color(0x3a3123);
		s.tabSelectedText = s.accent;
		s.chipSelected = s.tabSelected;
		s.chipSelectedBorder = s.accentMuted;
		s.chipSelectedText = s.accent;
		s.button = new Color(0xd6ad62);
		s.buttonHover = new Color(0xe2bd76);
		s.buttonText = new Color(0x241d12);
		s.buttonDisabled = new Color(0x3a3328);
		s.buttonDisabledText = s.textDim;
		s.combatBackground = new Color(0x3a2420);

		s.barTrack = new Color(0x433b2f);
		s.good = new Color(0x8bab6e);
		s.warning = new Color(0xd8b65c);
		s.bad = new Color(0xd9826b);

		s.titleFont = sans(Font.BOLD, 20);
		s.cardTitleFont = sans(Font.BOLD, 18);
		s.worldFont = sans(Font.PLAIN, 16);
		s.bodyFont = sans(Font.PLAIN, 14);
		s.labelFont = tracked(sans(Font.PLAIN, 12));
		s.smallFont = sans(Font.PLAIN, 11);
		s.noteFont = sans(Font.ITALIC, 12);
		s.buttonFont = sans(Font.BOLD, 15);
		s.antialiasText = true;
		s.uppercaseLabels = true;

		s.rowStyle = RowStyle.CARD;
		s.tabStyle = TabStyle.PILL;
		s.buttonStyle = ButtonStyle.FILLED;
		s.arc = 10;
		s.rowHeight = 52;
		s.rowGap = 6;
		s.padding = 16;
		s.sectionGap = 12;
		s.barHeight = 4;
		s.barMaxWidth = 110;
		s.tabHeight = 34;
		s.buttonWidth = 170;
		s.buttonHeight = 44;
		s.cardHeight = 70;
		return s;
	}

	/** Matches RuneLite's own panels: its colour scheme, RuneScape fonts and flat table rows. */
	private static Style runeLite()
	{
		Style s = new Style();
		s.background = ColorScheme.DARKER_GRAY_COLOR;
		s.surface = ColorScheme.DARK_GRAY_COLOR;
		s.inputBackground = ColorScheme.DARK_GRAY_COLOR;
		s.row = ColorScheme.DARKER_GRAY_COLOR;
		s.rowAlt = ColorScheme.DARK_GRAY_HOVER_COLOR;
		s.rowHover = ColorScheme.DARKER_GRAY_HOVER_COLOR;
		s.rowSelected = ColorScheme.DARK_GRAY_COLOR;
		s.selectionBar = ColorScheme.BRAND_ORANGE;
		s.border = ColorScheme.BORDER_COLOR;
		s.focusBorder = ColorScheme.BRAND_ORANGE;
		s.divider = ColorScheme.DARK_GRAY_COLOR;
		s.bevelLight = s.border;
		s.bevelDark = s.border;

		s.text = ColorScheme.TEXT_COLOR;
		s.textMuted = ColorScheme.LIGHT_GRAY_COLOR;
		s.textDim = ColorScheme.MEDIUM_GRAY_COLOR;
		s.title = Color.WHITE;
		s.label = ColorScheme.LIGHT_GRAY_COLOR;
		s.accent = ColorScheme.BRAND_ORANGE;
		s.accentMuted = ColorScheme.BRAND_ORANGE;
		// Same members/free colours as the World Hopper panel
		s.members = new Color(210, 193, 53);
		s.free = new Color(200, 200, 200);
		s.note = ColorScheme.GRAND_EXCHANGE_ALCH;
		s.activity = s.text;
		s.star = ColorScheme.BRAND_ORANGE;
		s.danger = new Color(251, 62, 62);

		s.tabSelected = ColorScheme.DARK_GRAY_COLOR;
		s.tabSelectedText = Color.WHITE;
		s.chipSelected = ColorScheme.DARK_GRAY_COLOR;
		s.chipSelectedBorder = ColorScheme.BRAND_ORANGE;
		s.chipSelectedText = Color.WHITE;
		s.button = ColorScheme.BRAND_ORANGE;
		s.buttonHover = new Color(240, 158, 20);
		s.buttonText = ColorScheme.DARKER_GRAY_COLOR;
		s.buttonDisabled = ColorScheme.DARK_GRAY_COLOR;
		s.buttonDisabledText = ColorScheme.MEDIUM_GRAY_COLOR;
		s.combatBackground = new Color(60, 25, 25);

		s.barTrack = ColorScheme.MEDIUM_GRAY_COLOR;
		s.good = ColorScheme.PROGRESS_COMPLETE_COLOR;
		s.warning = ColorScheme.PROGRESS_INPROGRESS_COLOR;
		s.bad = ColorScheme.PROGRESS_ERROR_COLOR;

		s.titleFont = FontManager.getRunescapeBoldFont();
		s.cardTitleFont = FontManager.getRunescapeBoldFont();
		s.worldFont = FontManager.getRunescapeFont();
		s.bodyFont = FontManager.getRunescapeFont();
		s.labelFont = FontManager.getRunescapeSmallFont();
		s.smallFont = FontManager.getRunescapeSmallFont();
		s.noteFont = FontManager.getRunescapeSmallFont();
		s.buttonFont = FontManager.getRunescapeBoldFont();
		s.antialiasText = false;
		s.uppercaseLabels = false;

		s.rowStyle = RowStyle.TABLE;
		s.tabStyle = TabStyle.UNDERLINE;
		s.buttonStyle = ButtonStyle.FILLED;
		s.arc = 0;
		s.rowHeight = 40;
		s.rowGap = 0;
		s.padding = 10;
		s.sectionGap = 8;
		s.barHeight = 3;
		s.barMaxWidth = 90;
		s.tabHeight = 30;
		s.buttonWidth = 140;
		s.buttonHeight = 34;
		s.cardHeight = 56;
		return s;
	}

	/** The game's own interface look: stone browns, bevelled edges, orange text with drop shadows. */
	private static Style oldSchool()
	{
		Style s = new Style();
		s.background = new Color(0x3e3529);
		s.surface = new Color(0x2f281f);
		s.inputBackground = new Color(0x2f281f);
		s.row = new Color(0x4a3f31);
		s.rowAlt = new Color(0x453b2e);
		s.rowHover = new Color(0x574a3a);
		s.rowSelected = new Color(0x665741);
		s.border = new Color(0x1c1811);
		s.focusBorder = new Color(0xff981f);
		s.divider = new Color(0x2a241b);
		s.bevelLight = new Color(0x6e604b);
		s.bevelDark = new Color(0x241e16);

		s.text = Color.WHITE;
		s.textMuted = new Color(0xff981f);
		s.textDim = new Color(0x9c8a6c);
		s.title = new Color(0xff981f);
		s.label = new Color(0xff981f);
		s.accent = Color.YELLOW;
		s.accentMuted = new Color(0xff981f);
		s.members = Color.YELLOW;
		s.free = Color.WHITE;
		s.note = new Color(0x00ffff);
		s.activity = new Color(0xff981f);
		s.star = Color.YELLOW;
		s.danger = new Color(0xff3030);

		s.tabSelected = new Color(0x665741);
		s.tabSelectedText = Color.WHITE;
		s.chipSelected = new Color(0x665741);
		s.chipSelectedBorder = Color.YELLOW;
		s.chipSelectedText = Color.WHITE;
		s.button = new Color(0x5a4c3a);
		s.buttonHover = new Color(0x6b5b46);
		s.buttonText = new Color(0xff981f);
		s.buttonDisabled = new Color(0x3a3127);
		s.buttonDisabledText = new Color(0x7d6d55);
		s.combatBackground = new Color(0x4a1f17);

		s.barTrack = new Color(0x2a241b);
		s.good = new Color(0x00ff00);
		s.warning = Color.YELLOW;
		s.bad = new Color(0xff0000);

		s.titleFont = FontManager.getRunescapeBoldFont();
		s.cardTitleFont = FontManager.getRunescapeBoldFont();
		s.worldFont = FontManager.getRunescapeBoldFont();
		s.bodyFont = FontManager.getRunescapeFont();
		s.labelFont = FontManager.getRunescapeSmallFont();
		s.smallFont = FontManager.getRunescapeSmallFont();
		s.noteFont = FontManager.getRunescapeSmallFont();
		s.buttonFont = FontManager.getRunescapeBoldFont();
		s.antialiasText = false;
		s.textShadow = true;
		s.uppercaseLabels = false;

		s.rowStyle = RowStyle.TABLE;
		s.tabStyle = TabStyle.PILL;
		s.buttonStyle = ButtonStyle.BEVEL;
		s.arc = 0;
		s.rowHeight = 38;
		s.rowGap = 2;
		s.padding = 10;
		s.sectionGap = 8;
		s.barHeight = 4;
		s.barMaxWidth = 90;
		s.tabHeight = 28;
		s.buttonWidth = 150;
		s.buttonHeight = 34;
		s.cardHeight = 56;
		return s;
	}

	/** Monochrome and dense: one neutral palette, hairline dividers, colour reserved for data. */
	private static Style minimal()
	{
		Style s = new Style();
		s.background = new Color(0x111113);
		s.surface = new Color(0x18181b);
		s.inputBackground = new Color(0x111113);
		s.row = s.background;
		s.rowHover = new Color(0x1a1a1e);
		s.rowSelected = new Color(0x222227);
		s.selectionBar = new Color(0xededef);
		s.border = new Color(0x2a2a2f);
		s.focusBorder = new Color(0x5a5a63);
		s.divider = new Color(0x1f1f23);
		s.bevelLight = s.border;
		s.bevelDark = s.border;

		s.text = new Color(0xededef);
		s.textMuted = new Color(0xa1a1aa);
		s.textDim = new Color(0x63636b);
		s.title = s.text;
		s.label = new Color(0x71717a);
		s.accent = s.text;
		s.accentMuted = s.textMuted;
		s.members = new Color(0xe2c275);
		s.free = s.textMuted;
		s.note = new Color(0x9db4d8);
		s.activity = s.text;
		s.star = new Color(0xe2c275);
		s.danger = new Color(0xf07a6a);

		s.tabSelected = s.surface;
		s.tabSelectedText = s.text;
		s.chipSelected = new Color(0x26262b);
		s.chipSelectedBorder = new Color(0x52525b);
		s.chipSelectedText = s.text;
		s.button = new Color(0xededef);
		s.buttonHover = Color.WHITE;
		s.buttonText = new Color(0x111113);
		s.buttonDisabled = new Color(0x1f1f23);
		s.buttonDisabledText = s.textDim;
		s.combatBackground = new Color(0x2a1716);

		s.barTrack = new Color(0x26262b);
		s.good = new Color(0x5fb98a);
		s.warning = new Color(0xd6b45a);
		s.bad = new Color(0xdd7463);

		s.titleFont = sans(Font.BOLD, 16);
		s.cardTitleFont = sans(Font.BOLD, 15);
		s.worldFont = sans(Font.PLAIN, 14);
		s.bodyFont = sans(Font.PLAIN, 13);
		s.labelFont = tracked(sans(Font.PLAIN, 12));
		s.smallFont = sans(Font.PLAIN, 11);
		s.noteFont = sans(Font.PLAIN, 11);
		s.buttonFont = sans(Font.BOLD, 13);
		s.antialiasText = true;
		s.uppercaseLabels = true;

		s.rowStyle = RowStyle.TABLE;
		s.tabStyle = TabStyle.UNDERLINE;
		s.buttonStyle = ButtonStyle.FILLED;
		s.rowDividers = true;
		s.arc = 6;
		s.rowHeight = 42;
		s.rowGap = 0;
		s.padding = 16;
		s.sectionGap = 12;
		s.barHeight = 3;
		s.barMaxWidth = 90;
		s.tabHeight = 30;
		s.buttonWidth = 140;
		s.buttonHeight = 36;
		s.cardHeight = 58;
		return s;
	}
}
