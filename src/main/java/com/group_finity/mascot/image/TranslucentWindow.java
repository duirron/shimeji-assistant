package com.group_finity.mascot.image;

import java.awt.Component;

/**
 * Original Author: Yuki Yamada of Group Finity (http://www.group-finity.com/Shimeji/)
 * Currently developed by Shimeji-ee Group.
 */

public interface TranslucentWindow
{
    public Component asComponent( );

    public void setImage( NativeImage image );

    public void updateImage( );
    
    public void dispose( );
    
    public void setAlwaysOnTop( boolean onTop );
    
    public void bringToFront( );

    /**
     * Puts the window above the other always-on-top windows again (the Windows taskbar
     * and other programs' topmost windows go above it when they are clicked).
     */
    public default void keepOnTop( )
    {
    }

    /**
     * Shows the current image at the given place. Windows that can should move and
     * redraw in one step, so the new picture never appears at the old place.
     */
    public default void showAt( final java.awt.Rectangle bounds )
    {
        asComponent( ).setBounds( bounds );
        updateImage( );
    }

    /**
     * Only this part of the screen shows the picture (null: all of it). On a wall between two
     * monitors, what goes past the wall would show on the other monitor.
     */
    public default void setClip( final java.awt.Rectangle area )
    {
    }

    /** A frame between two steps: the same picture, somewhere else. */
    public default void moveTo( final java.awt.Rectangle bounds )
    {
        asComponent( ).setLocation( bounds.x, bounds.y );
    }
}
