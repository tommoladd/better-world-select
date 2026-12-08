package com.betterworldselect;

import java.awt.geom.Path2D;

/**
 * Shapes shared by every {@link Style}.
 */
final class Theme
{
	private Theme()
	{
	}

	/**
	 * Five-pointed star centred on (cx, cy). Drawn as a shape rather than a glyph so it
	 * renders identically regardless of which fonts are installed.
	 */
	static Path2D star(double cx, double cy, double outerRadius)
	{
		double innerRadius = outerRadius * 0.45;
		Path2D path = new Path2D.Double();
		for (int i = 0; i < 10; i++)
		{
			double radius = i % 2 == 0 ? outerRadius : innerRadius;
			double angle = -Math.PI / 2 + i * Math.PI / 5;
			double x = cx + Math.cos(angle) * radius;
			double y = cy + Math.sin(angle) * radius;
			if (i == 0)
			{
				path.moveTo(x, y);
			}
			else
			{
				path.lineTo(x, y);
			}
		}
		path.closePath();
		return path;
	}
}
