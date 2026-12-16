package com.group_finity.mascot.notify;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Manager;
import com.group_finity.mascot.Mascot;

/**
 * The shimeji that says things. Everything said comes from the bubble of the real one, where
 * it is; if it is not on the screen, it is called and falls in from the top, already talking.
 */
public final class Messenger
{
    private static final Logger log = Logger.getLogger( Messenger.class.getName( ) );
    /** Further than this from the screens a shimeji is only parked, not coming. */
    private static final int PARKED = -1000;

    private Messenger( )
    {
    }

    /** @return the shimeji, which may still be falling in; null only if there is no character to show */
    public static Mascot find( )
    {
        try
        {
            final Manager manager = Main.getInstance( ).getManager( );
            final Mascot here = manager.findMessenger( );
            if( here != null )
            {
                return here;
            }
            if( manager.hasLiving( ) )
            {
                manager.callBackAll( );
            }
            else
            {
                final List<String> characters = Main.getInstance( ).getImageSets( );
                if( characters.isEmpty( ) )
                {
                    return null;
                }
                Main.getInstance( ).createMascot( characters.get( 0 ) );
            }
            final Mascot coming = manager.findAny( );
            if( coming != null )
            {
                coming.setPaused( false ); // it could not fall in
            }
            return coming;
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "No shimeji to say the message", e );
            return null;
        }
    }

    /**
     * Where the shimeji is, for the bubble to be next to it; while it is above the screen, the
     * place where it comes in.
     *
     * @return null if it was thrown off the screen
     */
    public static Rectangle where( final Mascot mascot )
    {
        if( mascot != null && mascot.isAway( ) )
        {
            return null;
        }
        Rectangle bounds = mascot == null ? null : mascot.getScreenBounds( );
        if( bounds == null && mascot != null )
        {
            bounds = mascot.getBounds( );
        }
        if( bounds != null && bounds.y > PARKED )
        {
            for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
            {
                if( device.getDefaultConfiguration( ).getBounds( ).contains( bounds.getCenterX( ), bounds.getCenterY( ) ) )
                {
                    return bounds;
                }
            }
            for( final GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment( ).getScreenDevices( ) )
            {
                final Rectangle screen = usable( device.getDefaultConfiguration( ) );
                if( bounds.getCenterX( ) >= screen.x && bounds.getCenterX( ) < screen.x + screen.width )
                {
                    return new Rectangle( bounds.x, Math.max( screen.y, Math.min( bounds.y, screen.y + screen.height - bounds.height ) ), bounds.width, bounds.height );
                }
            }
        }
        final Rectangle screen = usable( GraphicsEnvironment.getLocalGraphicsEnvironment( ).getDefaultScreenDevice( ).getDefaultConfiguration( ) );
        return new Rectangle( screen.x + screen.width / 2 - 64, screen.y, 128, 128 );
    }

    private static Rectangle usable( final GraphicsConfiguration config )
    {
        final Rectangle bounds = config.getBounds( );
        final Insets insets = Toolkit.getDefaultToolkit( ).getScreenInsets( config );
        return new Rectangle( bounds.x + insets.left, bounds.y + insets.top,
                              bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom );
    }
}
