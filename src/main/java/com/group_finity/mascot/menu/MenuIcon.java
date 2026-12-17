package com.group_finity.mascot.menu;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.Icon;

/**
 * A small symbol in front of a menu item, drawn from the Segoe UI Symbol font: no picture
 * files, sharp at any scale, in the colour of the Aizen's sash.
 */
public final class MenuIcon implements Icon
{
    /** The Aizen's sash; the panel of the server uses the same. */
    public static final Color SASH = new Color( 0xB3205C );

    private static final Font FONT = new Font( "Segoe UI Symbol", Font.PLAIN, 15 );

    private final String symbol;
    private final int size;

    /** @param codePoint a symbol of Segoe UI Symbol, such as 0x1F4AC (a speech balloon) */
    public MenuIcon( final int codePoint, final float scale )
    {
        symbol = new String( Character.toChars( codePoint ) );
        size = Math.round( 20 * scale );
    }

    @Override
    public void paintIcon( final Component component, final Graphics graphics, final int x, final int y )
    {
        final Graphics2D g = (Graphics2D)graphics.create( );
        try
        {
            g.setRenderingHint( RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON );
            g.setRenderingHint( RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON );
            g.setFont( FONT.deriveFont( size * 0.78f ) );
            g.setColor( component.isEnabled( ) ? SASH : Color.GRAY );
            final FontMetrics metrics = g.getFontMetrics( );
            final int width = metrics.stringWidth( symbol );
            g.drawString( symbol, x + ( size - width ) / 2, y + ( size - metrics.getHeight( ) ) / 2 + metrics.getAscent( ) );
        }
        finally
        {
            g.dispose( );
        }
    }

    @Override
    public int getIconWidth( )
    {
        return size;
    }

    @Override
    public int getIconHeight( )
    {
        return size;
    }
}
