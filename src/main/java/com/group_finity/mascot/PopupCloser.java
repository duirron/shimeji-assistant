package com.group_finity.mascot;

import java.awt.Component;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;

import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.MenuElement;
import javax.swing.Timer;

import com.sun.jna.Platform;

/**
 * Closes the shimeji's right-click menu when the user clicks anywhere outside it. Java only
 * closes a menu on outside clicks inside its own windows, and the shimeji's window never
 * has the focus, so a click on the desktop or another program left the menu open.
 */
final class PopupCloser
{
    private static final int VK_LBUTTON = 0x01;
    private static final int VK_RBUTTON = 0x02;
    private static final int VK_MBUTTON = 0x04;

    private PopupCloser( )
    {
    }

    static void watch( final JPopupMenu popup )
    {
        if( !Platform.isWindows( ) )
        {
            return;
        }
        final Timer timer = new Timer( 60, null );
        // Ignore the button still held from the click that opened the menu
        final boolean[ ] released = { false };
        timer.addActionListener( e ->
        {
            if( !popup.isVisible( ) )
            {
                timer.stop( );
                return;
            }
            final boolean pressed = down( VK_LBUTTON ) || down( VK_RBUTTON ) || down( VK_MBUTTON );
            if( !pressed )
            {
                released[ 0 ] = true;
                return;
            }
            if( !released[ 0 ] )
            {
                return;
            }
            final PointerInfo pointer = MouseInfo.getPointerInfo( );
            if( pointer != null && !inside( popup, pointer.getLocation( ) ) )
            {
                timer.stop( );
                popup.setVisible( false );
            }
        } );
        timer.start( );
    }

    private static boolean down( final int key )
    {
        return ( com.sun.jna.platform.win32.User32.INSTANCE.GetAsyncKeyState( key ) & 0x8000 ) != 0;
    }

    /** Inside the menu or any of its open submenus. */
    private static boolean inside( final JPopupMenu menu, final Point point )
    {
        if( menu.isShowing( ) && new Rectangle( menu.getLocationOnScreen( ), menu.getSize( ) ).contains( point ) )
        {
            return true;
        }
        for( final MenuElement element : menu.getSubElements( ) )
        {
            final Component component = element.getComponent( );
            if( component instanceof JMenu sub && sub.isPopupMenuVisible( ) && inside( sub.getPopupMenu( ), point ) )
            {
                return true;
            }
        }
        return false;
    }
}
