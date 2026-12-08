package com.betterworldselect;

import java.awt.BasicStroke;
import java.awt.Color;

import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.IndexDataBase;
import net.runelite.api.SpritePixels;
import net.runelite.client.util.ImageUtil;

/**
 * Builds a replacement login screen background that is the game's default artwork with a
 * "World selector" button painted on top of it.
 * <p>
 * The client draws its default background from the cache file {@code titlewide.png}: the image
 * is the left half of the artwork, and the client mirrors it to produce the right half,
 * overlapping by one pixel. The combined image is centred horizontally in the canvas at y = 0.
 * A custom background passed to {@link Client#setLoginScreen} that is wider than 765px is
 * drawn the same way, so rebuilding the mirrored image keeps the artwork pixel-identical.
 * <p>
 * All methods must be called on the client thread.
 */
@Slf4j
@Singleton
class LoginButtonRenderer
{
	/** Width of the fixed login area that the login box and buttons are laid out in. */
	static final int LOGIN_AREA_WIDTH = 765;

	/** Button bounds relative to the top-left of the 765x503 login area. */
	static final int BUTTON_WIDTH = 150;
	static final int BUTTON_HEIGHT = 30;
	static final int BUTTON_X = (LOGIN_AREA_WIDTH - BUTTON_WIDTH) / 2;
	static final int BUTTON_Y = 466;

	/** Cache index holding binary files such as the title screen artwork. No gameval constant exists for cache indexes. */
	private static final int BINARY_INDEX = 10;
	/** Upper bound on archive ids to probe in the binary index; it only holds a handful of files. */
	private static final int MAX_ARCHIVE_PROBE = 64;

	/** Archives already decoded as images, keyed by archive id. */
	private final Map<Integer, CacheImage> decodedImages = new HashMap<>();
	/** Archives that loaded but aren't images, so they aren't fetched again on retries. */
	private final Set<Integer> nonImageArchives = new HashSet<>();

	private BufferedImage defaultBackground;

	private static final class CacheImage
	{
		private final BufferedImage image;
		private final boolean png;

		private CacheImage(BufferedImage image, boolean png)
		{
			this.image = image;
			this.png = png;
		}
	}

	boolean hasDefaultBackground()
	{
		return defaultBackground != null;
	}

	/**
	 * Tries to load the default login artwork from the cache.
	 * <p>
	 * The client discards title screen data once it has drawn it, so the first request for an
	 * archive usually returns null while the client re-reads it from disk. Callers should retry
	 * on later client ticks until this returns true.
	 *
	 * @param finalAttempt use the best image found so far even if some archives are still loading
	 * @return true when loading has finished, whether or not the artwork was found
	 */
	boolean loadDefaultBackground(Client client, boolean finalAttempt)
	{
		if (defaultBackground != null)
		{
			return true;
		}

		IndexDataBase index = client.getIndex(BINARY_INDEX);
		if (index == null)
		{
			return finalAttempt;
		}

		boolean pending = false;
		for (int archive = 0; archive < MAX_ARCHIVE_PROBE; archive++)
		{
			if (decodedImages.containsKey(archive) || nonImageArchives.contains(archive))
			{
				continue;
			}

			int[] fileIds;
			try
			{
				fileIds = index.getFileIds(archive);
			}
			catch (RuntimeException e)
			{
				// Archive ids can be sparse, and out-of-range ids throw rather than return null
				nonImageArchives.add(archive);
				continue;
			}

			if (fileIds == null || fileIds.length != 1)
			{
				nonImageArchives.add(archive);
				continue;
			}

			byte[] data = index.loadData(archive, fileIds[0]);
			if (data == null)
			{
				// Requesting the data makes the client load it; it should be available on a later tick
				pending = true;
				continue;
			}

			boolean png = isPng(data);
			if (!png && !isJpeg(data))
			{
				nonImageArchives.add(archive);
				continue;
			}

			BufferedImage image = decode(data);
			if (image == null)
			{
				nonImageArchives.add(archive);
				continue;
			}

			log.debug("Login background candidate: archive {} {} {}x{}", archive, png ? "png" : "jpg", image.getWidth(), image.getHeight());
			decodedImages.put(archive, new CacheImage(image, png));
		}

		if (pending && !finalAttempt)
		{
			return false;
		}

		defaultBackground = pickBackground();
		if (defaultBackground == null)
		{
			log.debug("Could not find the default login background in the cache (pending archives: {})", pending);
		}
		else
		{
			log.debug("Using login background {}x{}", defaultBackground.getWidth(), defaultBackground.getHeight());
		}
		return true;
	}

	/**
	 * Prefers the largest PNG (titlewide.png, the half image the client mirrors). Falls back to
	 * the largest JPEG (the older full-width title.jpg), which is used as-is.
	 */
	private BufferedImage pickBackground()
	{
		CacheImage bestPng = null;
		CacheImage bestJpeg = null;
		for (CacheImage candidate : decodedImages.values())
		{
			if (candidate.png)
			{
				bestPng = larger(bestPng, candidate);
			}
			else
			{
				bestJpeg = larger(bestJpeg, candidate);
			}
		}

		if (bestPng != null)
		{
			return mirror(bestPng.image);
		}
		return bestJpeg != null ? bestJpeg.image : null;
	}

	private static CacheImage larger(CacheImage current, CacheImage candidate)
	{
		if (current == null)
		{
			return candidate;
		}
		long currentArea = (long) current.image.getWidth() * current.image.getHeight();
		long candidateArea = (long) candidate.image.getWidth() * candidate.image.getHeight();
		return candidateArea > currentArea ? candidate : current;
	}

	/**
	 * Requires {@link #hasDefaultBackground()} to be true.
	 */
	SpritePixels createBackground(Client client, Style style)
	{
		BufferedImage background = defaultBackground;
		BufferedImage composed = new BufferedImage(background.getWidth(), background.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = composed.createGraphics();
		try
		{
			g.drawImage(background, 0, 0, null);
			int loginAreaX = (composed.getWidth() - LOGIN_AREA_WIDTH) / 2;
			paintButton(g, loginAreaX + BUTTON_X, BUTTON_Y, style);
		}
		finally
		{
			g.dispose();
		}

		return ImageUtil.getImageSpritePixels(composed, client);
	}

	/**
	 * Button bounds in canvas coordinates. The login area is centred horizontally in the canvas.
	 */
	static Rectangle buttonBounds(int canvasWidth)
	{
		int loginAreaX = (canvasWidth - LOGIN_AREA_WIDTH) / 2;
		return new Rectangle(loginAreaX + BUTTON_X, BUTTON_Y, BUTTON_WIDTH, BUTTON_HEIGHT);
	}

	private static void paintButton(Graphics2D g, int x, int y, Style style)
	{
		style.applyHints(g);

		Color textColor;
		if (style.buttonStyle == Style.ButtonStyle.BEVEL)
		{
			g.setColor(style.button);
			g.fillRect(x, y, BUTTON_WIDTH, BUTTON_HEIGHT);
			style.paintBevel(g, x, y, BUTTON_WIDTH, BUTTON_HEIGHT, false);
			textColor = style.buttonText;
		}
		else
		{
			Shape shape = new RoundRectangle2D.Float(x + 0.75f, y + 0.75f, BUTTON_WIDTH - 1.5f, BUTTON_HEIGHT - 1.5f,
				Math.max(4, style.arc), Math.max(4, style.arc));
			g.setColor(style.surface);
			g.fill(shape);
			g.setStroke(new BasicStroke(1.5f));
			g.setColor(style.accentMuted);
			g.draw(shape);
			textColor = style.accent;
		}

		g.setFont(style.buttonFont);
		FontMetrics fm = g.getFontMetrics();
		String label = "World selector";
		int iconSize = 12;
		int gap = 6;
		int contentWidth = iconSize + gap + fm.stringWidth(label);
		int contentX = x + (BUTTON_WIDTH - contentWidth) / 2;
		int centerY = y + BUTTON_HEIGHT / 2;

		paintGlobe(g, contentX, centerY - iconSize / 2, iconSize, textColor);
		style.drawText(g, label, contentX + iconSize + gap, centerY + (fm.getAscent() - fm.getDescent()) / 2, textColor);
	}

	private static void paintGlobe(Graphics2D g, int x, int y, int size, Color color)
	{
		g.setColor(color);
		g.setStroke(new BasicStroke(1.2f));
		g.drawOval(x, y, size, size);
		g.drawOval(x + size / 4, y, size / 2, size);
		g.drawLine(x, y + size / 2, x + size, y + size / 2);
	}

	private static BufferedImage mirror(BufferedImage half)
	{
		int width = half.getWidth();
		int height = half.getHeight();
		BufferedImage full = new BufferedImage(width * 2 - 1, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = full.createGraphics();
		try
		{
			// Right half first so the left half wins on the overlapping centre column, as in the client
			g.drawImage(half, width - 1, 0, width * 2 - 1, height, width, 0, 0, height, null);
			g.drawImage(half, 0, 0, null);
		}
		finally
		{
			g.dispose();
		}
		return full;
	}

	private static boolean isPng(byte[] data)
	{
		return data.length > 8
			&& (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
	}

	private static boolean isJpeg(byte[] data)
	{
		return data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
	}

	private static BufferedImage decode(byte[] data)
	{
		try
		{
			return ImageIO.read(new ByteArrayInputStream(data));
		}
		catch (IOException e)
		{
			log.debug("Failed to decode cache image", e);
			return null;
		}
	}
}
