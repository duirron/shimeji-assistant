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

        final boolean hasIcon = hasIcon( n.source( ) );
        final int icon = hasIcon ? (int)Math.round( 22 * scale ) : 0;
        final int iconGap = hasIcon ? (int)Math.round( 8 * scale ) : 0;

        final StringBuilder html = new StringBuilder( );
        html.append( "<b style='font-size:" ).append( fontSize + 2 ).append( "pt'>" ).append( escape( drawable( n.title( ) ) ) ).append( "</b>" );
        if( !n.message( ).isEmpty( ) )
        {
            html.append( "<br>" ).append( escape( drawable( n.message( ) ) ).replace( "\n", "<br>" ) );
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

        final int boxW = label.getWidth( ) + icon + iconGap + padding * 2;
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
        if( hasIcon )
        {
            // on the line of the title
            final int titleHeight = label.getFontMetrics( label.getFont( ).deriveFont( Font.BOLD, fontSize + 2f ) ).getHeight( );
            paintIcon( g, n.source( ), 0, Math.max( 0, ( titleHeight - icon ) / 2 ), icon );
            g.translate( icon + iconGap, 0 );
        }
        label.paint( g );
        g.dispose( );
        return image;
    }

    /** Where the message came from, shown by an icon instead of words; the Aizen's own words have none. */
    static boolean hasIcon( final String source )
    {
        return switch( source == null ? "" : source )
        {
            case "whatsapp", "email", "outlook", "calendar", "nextcloud", "lembrete", "servidor", "trava", "claude", "mensagem" -> true;
            default -> false;
        };
    }

    /** A white drawing in a round coloured badge, in a box of 24 units. */
    private static void paintIcon( final Graphics2D g, final String source, final int x, final int y, final int size )
    {
        if( source.equals( "whatsapp" ) )
        {
            paintWhatsApp( g, x, y, size );
            return;
        }
        final Graphics2D icon = (Graphics2D)g.create( );
        icon.translate( x, y );
        final double s = size / 24.0;
        icon.scale( s, s );
        icon.setRenderingHint( RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE );
        icon.setColor( switch( source )
        {
            case "email", "outlook" -> new Color( 0x0F6CBD );
            case "calendar" -> new Color( 0xD93025 );
            case "nextcloud" -> new Color( 0x0082C9 );
            case "lembrete" -> new Color( 0xE37400 );
            case "servidor" -> new Color( 0x4A5563 );
            case "trava" -> new Color( 0x5B3F8C );
            case "claude" -> new Color( 0xC15F3C );
            default -> new Color( 0xB3205C );
        } );
        icon.fill( new java.awt.geom.Ellipse2D.Double( 0, 0, 24, 24 ) );
        icon.setColor( Color.WHITE );
        icon.setStroke( new BasicStroke( 1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND ) );
        switch( source )
        {
            case "email", "outlook" ->
            {
                icon.draw( new RoundRectangle2D.Double( 5.5, 7.5, 13, 9.5, 2, 2 ) );
                final Path2D flap = new Path2D.Double( );
                flap.moveTo( 6, 8.5 );
                flap.lineTo( 12, 13 );
                flap.lineTo( 18, 8.5 );
                icon.draw( flap );
            }
            case "calendar" ->
            {
                icon.draw( new RoundRectangle2D.Double( 6, 7, 12, 11, 2, 2 ) );
                icon.fill( new java.awt.geom.Rectangle2D.Double( 6, 7, 12, 3.2 ) );
                icon.draw( new java.awt.geom.Line2D.Double( 9, 5.5, 9, 8 ) );
                icon.draw( new java.awt.geom.Line2D.Double( 15, 5.5, 15, 8 ) );
                for( int i = 0; i < 3; i++ )
                {
                    icon.fill( new java.awt.geom.Rectangle2D.Double( 8.2 + i * 3, 12, 1.8, 1.8 ) );
                    icon.fill( new java.awt.geom.Rectangle2D.Double( 8.2 + i * 3, 15, 1.8, 1.8 ) );
                }
            }
            case "nextcloud" ->
            {
                final java.awt.geom.Area cloud = new java.awt.geom.Area( new java.awt.geom.Ellipse2D.Double( 5, 11, 7, 6 ) );
                cloud.add( new java.awt.geom.Area( new java.awt.geom.Ellipse2D.Double( 8.5, 7, 8, 8 ) ) );
                cloud.add( new java.awt.geom.Area( new java.awt.geom.Ellipse2D.Double( 13, 10.5, 6.5, 6.5 ) ) );
                cloud.add( new java.awt.geom.Area( new java.awt.geom.Rectangle2D.Double( 8.5, 13, 7.5, 4 ) ) );
                icon.fill( cloud );
            }
            case "lembrete" ->
            {
                icon.draw( new java.awt.geom.Ellipse2D.Double( 6.5, 7, 11, 11 ) );
                final Path2D hands = new Path2D.Double( );
                hands.moveTo( 12, 9.5 );
                hands.lineTo( 12, 12.5 );
                hands.lineTo( 14.3, 14 );
                icon.draw( hands );
                icon.draw( new java.awt.geom.Line2D.Double( 5.5, 7.5, 7.5, 5.5 ) );
                icon.draw( new java.awt.geom.Line2D.Double( 18.5, 7.5, 16.5, 5.5 ) );
            }
            case "servidor" ->
            {
                icon.draw( new RoundRectangle2D.Double( 6.5, 6, 11, 5, 1.5, 1.5 ) );
                icon.draw( new RoundRectangle2D.Double( 6.5, 13, 11, 5, 1.5, 1.5 ) );
                icon.fill( new java.awt.geom.Ellipse2D.Double( 8.5, 7.8, 1.5, 1.5 ) );
                icon.fill( new java.awt.geom.Ellipse2D.Double( 8.5, 14.8, 1.5, 1.5 ) );
            }
            case "trava" ->
            {
                icon.fill( new RoundRectangle2D.Double( 7, 11, 10, 7.5, 2, 2 ) );
                icon.draw( new java.awt.geom.Arc2D.Double( 9, 6, 6, 8.5, 0, 180, java.awt.geom.Arc2D.OPEN ) );
                icon.draw( new java.awt.geom.Line2D.Double( 9, 10.3, 9, 11.5 ) );
                icon.draw( new java.awt.geom.Line2D.Double( 15, 10.3, 15, 11.5 ) );
            }
            case "claude" ->
            {
                for( int i = 0; i < 8; i++ )
                {
                    final double angle = Math.PI * i / 4;
                    icon.draw( new java.awt.geom.Line2D.Double( 12 + Math.cos( angle ) * 1.8, 12 + Math.sin( angle ) * 1.8,
                                                                12 + Math.cos( angle ) * 6.2, 12 + Math.sin( angle ) * 6.2 ) );
                }
            }
            default ->
            {
                final Path2D bubble = new Path2D.Double( new RoundRectangle2D.Double( 6, 6.5, 12, 8.5, 3, 3 ) );
                bubble.moveTo( 9, 15 );
                bubble.lineTo( 8.5, 18 );
                bubble.lineTo( 12, 15 );
                icon.fill( new java.awt.geom.Area( bubble ) );
            }
        }
        icon.dispose( );
    }

    /** The green round balloon with a phone, as the icon of WhatsApp. */
    private static void paintWhatsApp( final Graphics2D g, final int x, final int y, final int size )
    {
        final Graphics2D icon = (Graphics2D)g.create( );
        icon.translate( x, y );
        final double s = size / 24.0;
        icon.scale( s, s );
        final java.awt.geom.Area shape = new java.awt.geom.Area( new java.awt.geom.Ellipse2D.Double( 1.5, 0.5, 22, 22 ) );
        final Path2D tail = new Path2D.Double( );
        tail.moveTo( 0, 24 );
        tail.lineTo( 2.5, 16 );
        tail.lineTo( 8, 21.5 );
        tail.closePath( );
        shape.add( new java.awt.geom.Area( tail ) );
        icon.setColor( new Color( 0x25, 0xD3, 0x66 ) );
        icon.fill( shape );
        icon.setColor( Color.WHITE );
        icon.setStroke( new BasicStroke( 1.6f ) );
        icon.draw( new java.awt.geom.Ellipse2D.Double( 4.5, 3.5, 16, 16 ) );
        // the handset
        final Path2D phone = new Path2D.Double( );
        phone.moveTo( 8.6, 7.6 );
        phone.curveTo( 9.2, 7.0, 10.0, 7.2, 10.3, 7.9 );
        phone.lineTo( 10.9, 9.4 );
        phone.curveTo( 11.1, 9.9, 10.8, 10.3, 10.4, 10.6 );
        phone.curveTo( 10.9, 12.0, 12.0, 13.1, 13.4, 13.6 );
        phone.curveTo( 13.7, 13.2, 14.1, 12.9, 14.6, 13.1 );
        phone.lineTo( 16.1, 13.7 );
        phone.curveTo( 16.8, 14.0, 17.0, 14.8, 16.4, 15.4 );
        phone.curveTo( 15.3, 16.6, 13.4, 16.4, 11.4, 14.6 );
        phone.curveTo( 9.6, 12.6, 7.4, 9.8, 8.6, 7.6 );
        phone.closePath( );
        icon.fill( phone );
        icon.dispose( );
    }

    /**
     * Java draws one emoji at a time, in one colour: skin tones, the joined ones (a family is three
     * people and a joiner), flags and the "as a picture" marks come out as boxes. They become the
     * plain emoji, and a flag its two letters.
     */
    static String drawable( final String text )
    {
        final StringBuilder out = new StringBuilder( text.length( ) );
        final int[ ] points = text.codePoints( ).toArray( );
        for( int i = 0; i < points.length; i++ )
        {
            final int c = points[ i ];
            if( c == 0x200D )
            {
                // what is joined to the emoji before goes away, with its own marks
                i++;
                while( i + 1 < points.length && isMark( points[ i + 1 ] ) )
                {
                    i++;
                }
            }
            else if( c >= 0x1F1E6 && c <= 0x1F1FF )
            {
                out.append( (char)( 'A' + c - 0x1F1E6 ) );
            }
            else if( !isMark( c ) )
            {
                out.appendCodePoint( c );
            }
        }
        return out.toString( );
    }

    private static boolean isMark( final int c )
    {
        return c == 0xFE0E || c == 0xFE0F || c == 0x20E3 || ( c >= 0x1F3FB && c <= 0x1F3FF ) || ( c >= 0xE0020 && c <= 0xE007F );
    }

    private static String escape( final String text )
    {
        return text.replace( "&", "&amp;" ).replace( "<", "&lt;" ).replace( ">", "&gt;" );
    }
}
