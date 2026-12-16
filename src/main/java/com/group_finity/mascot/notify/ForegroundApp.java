package com.group_finity.mascot.notify;

import java.nio.file.Paths;
import java.util.Collection;

import com.group_finity.mascot.win.jna.User32;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

/**
 * Which program the user is working in right now.
 */
final class ForegroundApp
{
    private ForegroundApp( )
    {
    }

    /**
     * @return the executable name of the program that owns the focused window
     *         (for example "Code.exe"), or null if it cannot be found out
     */
    static String executableName( )
    {
        if( !Platform.isWindows( ) )
        {
            return null;
        }
        try
        {
            final Pointer window = User32.INSTANCE.GetForegroundWindow( );
            if( window == null )
            {
                return null;
            }
            final IntByReference pid = new IntByReference( );
            User32.INSTANCE.GetWindowThreadProcessId( window, pid );
            return ProcessHandle.of( pid.getValue( ) )
                                .flatMap( process -> process.info( ).command( ) )
                                .map( command -> Paths.get( command ).getFileName( ).toString( ) )
                                .orElse( null );
        }
        catch( final RuntimeException | LinkageError e )
        {
            return null;
        }
    }

    /**
     * Brings the main window of a running program to the front, for example "Code.exe".
     * Works right after the user clicked one of our windows, which Windows requires.
     */
    static void activate( final String executable )
    {
        if( !Platform.isWindows( ) || executable == null || executable.isBlank( ) )
        {
            return;
        }
        final Pointer[] found = new Pointer[ 1 ];
        User32.INSTANCE.EnumWindows( ( window, arg ) ->
        {
            if( User32.INSTANCE.IsWindowVisible( window ) == 0 || User32.INSTANCE.GetWindowTextW( window, new char[ 2 ], 2 ) == 0 )
            {
                return true; // hidden or untitled helper window
            }
            final IntByReference pid = new IntByReference( );
            User32.INSTANCE.GetWindowThreadProcessId( window, pid );
            final String name = ProcessHandle.of( pid.getValue( ) )
                                             .flatMap( process -> process.info( ).command( ) )
                                             .map( command -> Paths.get( command ).getFileName( ).toString( ) )
                                             .orElse( "" );
            if( name.equalsIgnoreCase( executable ) )
            {
                found[ 0 ] = window;
                return false;
            }
            return true;
        }, null );

        if( found[ 0 ] != null )
        {
            if( User32.INSTANCE.IsIconic( found[ 0 ] ) != 0 )
            {
                User32.INSTANCE.ShowWindow( found[ 0 ], User32.SW_RESTORE );
            }
            User32.INSTANCE.SetForegroundWindow( found[ 0 ] );
        }
    }

    /**
     * Brings one of our own windows to the front with the keyboard focus. Windows
     * refuses that to a program the user is not using; a short ALT key press counts as
     * the user's own input and makes it allowed.
     */
    static void forceForeground( final java.awt.Window window )
    {
        window.toFront( );
        window.requestFocus( );
        if( !Platform.isWindows( ) )
        {
            return;
        }
        try
        {
            final Pointer hWnd = com.sun.jna.Native.getComponentPointer( window );
            if( hWnd != null )
            {
                User32.INSTANCE.keybd_event( (byte)User32.VK_MENU, (byte)0, 0, null );
                User32.INSTANCE.SetForegroundWindow( hWnd );
                User32.INSTANCE.keybd_event( (byte)User32.VK_MENU, (byte)0, User32.KEYEVENTF_KEYUP, null );
            }
        }
        catch( final RuntimeException | LinkageError e )
        {
            // the user can still click the window
        }
    }

    /** True if Windows itself says that this window has the keyboard: Java can be wrong about it, for example after the lock screen. */
    static boolean isForeground( final java.awt.Window window )
    {
        if( !Platform.isWindows( ) )
        {
            return window.isFocused( );
        }
        try
        {
            final Pointer current = User32.INSTANCE.GetForegroundWindow( );
            return current != null && current.equals( com.sun.jna.Native.getComponentPointer( window ) );
        }
        catch( final RuntimeException | LinkageError e )
        {
            return window.isFocused( );
        }
    }

    /** True if the focused window belongs to one of the given executables (case-insensitive). */
    static boolean isAnyOf( final Collection<String> executables )
    {
        if( executables == null || executables.isEmpty( ) )
        {
            return false;
        }
        final String current = executableName( );
        return current != null && executables.stream( ).anyMatch( current::equalsIgnoreCase );
    }
}
