package com.group_finity.mascot.lock;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

/** Whether Windows itself is locked (Windows+L, the lock screen): nothing of ours can be used then. */
public final class WindowsSession
{
    private static final int CURRENT_SESSION = -1;
    private static final int SESSION_INFO_EX = 25;
    /** WTSINFOEXW: the level, then (8 bytes on) the session's number, its state and its flags. */
    private static final int FLAGS_OFFSET = 16;
    private static final int LOCKED = 0;

    private interface Wts extends StdCallLibrary
    {
        Wts INSTANCE = Native.load( "Wtsapi32", Wts.class, W32APIOptions.UNICODE_OPTIONS );

        boolean WTSQuerySessionInformation( Pointer server, int session, int what, PointerByReference buffer, IntByReference size );

        void WTSFreeMemory( Pointer memory );
    }

    private WindowsSession( )
    {
    }

    public static boolean isLocked( )
    {
        if( !Platform.isWindows( ) )
        {
            return false;
        }
        try
        {
            final PointerByReference buffer = new PointerByReference( );
            final IntByReference size = new IntByReference( );
            if( !Wts.INSTANCE.WTSQuerySessionInformation( null, CURRENT_SESSION, SESSION_INFO_EX, buffer, size ) )
            {
                return false;
            }
            try
            {
                return size.getValue( ) >= FLAGS_OFFSET + 4 && buffer.getValue( ).getInt( FLAGS_OFFSET ) == LOCKED;
            }
            finally
            {
                Wts.INSTANCE.WTSFreeMemory( buffer.getValue( ) );
            }
        }
        catch( final RuntimeException | LinkageError e )
        {
            return false;
        }
    }
}
