package com.group_finity.mascot.notify;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

import javax.swing.JLabel;

/** Draws the speech bubble of a message. */
final class BubblePainter
{
    private BubblePainter( )
    {
    }

    /**
     * The speech bubble as a picture.
     * @param tailRight true = the tail points right (the speaker is on the right), false = left
     */
    static BufferedImage renderBubble( final Notification n, final int waiting, final double scale, final boolean tailRight )
    {
        final int padding = (int)Math.round( 14 * scale );
        final int tail = (int)Math.round( 14 * scale );
        final int maxTextWidth = (int)Math.round( 320 * scale );
        final int fontSize = (int)Math.round( 13 * scale );

        final StringBuilder html = new StringBuilder( );
        html.append( "<b style='font-size:" ).append( fontSize + 2 ).append( "pt'>" ).append( escape( n.title( ) ) ).append( "</b>" );
        if( !n.message( ).isEmpty( ) )
        {
            html.append( "<br>" ).append( escape( n.message( ) ).replace( "\n", "<br>" ) );
        }
        String footer = n.onClick( ) != null ? "Clique para abrir" : "Clique para fechar";
        if( waiting > 0 )
        {
            footer += waiting == 1 ? " • mais 1 aviso" : " • mais " + waiting + " avisos";
        }
        html.append( "<br><span style='color:#777777;font-size:" ).append( Math.max( 8, fontSize - 3 ) ).append( "pt'>" )
            .append( footer ).append( "</span>" );

        final JLabel label = new JLabel( "<html>" + html + "</html>" );
        label.setFont( new Font( "Segoe UI", Font.PLAIN, fontSize ) );
        label.setForeground( new Color( 0x22, 0x22, 0x22 ) );
        if( label.getPreferredSize( ).width > maxTextWidth )
        {
            label.setText( "<html><div style='width:" + maxTextWidth + "px'>" + html + "</div></html>" );
        }
        label.setSize( label.getPreferredSize( ) );

        final int boxW = label.getWidth( ) + padding * 2;
        final int boxH = label.getHeight( ) + padding * 2;
        final float stroke = (float)( 1.5 * scale );
        final int margin = (int)Math.ceil( stroke );
        final BufferedImage image = new BufferedImage( boxW + tail + margin * 2, boxH + margin * 2, BufferedImage.TYPE_INT_ARGB );
        final Graphics2D g = image.createGraphics( );
        g.setRenderingHint( RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON );
        g.setRenderingHint( RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB );
        g.translate( margin, margin );

        // Rounded box plus a tail pointing at the speaker
        final double arc = 20 * scale;
        final double boxX = tailRight ? 0 : tail;
        final Path2D shape = new Path2D.Double( new RoundRectangle2D.Double( boxX, 0, boxW, boxH, arc, arc ) );
        final double tailY = boxH / 2.0;
        final Path2D tailShape = new Path2D.Double( );
        if( tailRight )
        {
            tailShape.moveTo( boxW - stroke, tailY - tail * 0.7 );
            tailShape.lineTo( boxW + tail, tailY );
            tailShape.lineTo( boxW - stroke, tailY + tail * 0.7 );
        }
        else
        {
            tailShape.moveTo( tail + stroke, tailY - tail * 0.7 );
            tailShape.lineTo( 0, tailY );
            tailShape.lineTo( tail + stroke, tailY + tail * 0.7 );
        }
        tailShape.closePath( );
        final java.awt.geom.Area outline = new java.awt.geom.Area( shape );
        outline.add( new java.awt.geom.Area( tailShape ) );

        g.setColor( new Color( 255, 255, 255, 248 ) );
        g.fill( outline );
        g.setColor( new Color( 0x44, 0x44, 0x44 ) );
        g.setStroke( new BasicStroke( stroke ) );
        g.draw( outline );

        g.translate( boxX + padding, padding );
        label.paint( g );
        g.dispose( );
        return image;
    }

    private static String escape( final String text )
    {
        return text.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( ">", "&gt;" );
    }
}
