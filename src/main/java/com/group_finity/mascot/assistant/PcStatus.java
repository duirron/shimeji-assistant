package com.group_finity.mascot.assistant;

import com.group_finity.mascot.lock.LockService;
import com.sun.jna.Platform;

/** "Aizen, como está o computador de casa?": on for how long, in use or not, locked or not. */
final class PcStatus
{
    private PcStatus( )
    {
    }

    static String describe( )
    {
        final StringBuilder text = new StringBuilder( "Ligado há " ).append( duration( uptimeMillis( ) ) ).append( '.' );
        if( Platform.isWindows( ) )
        {
            final long idle = LockService.idleMillis( );
            text.append( idle < 60_000 ? " Alguém está usando agora." : " Sem uso há " + duration( idle ) + '.' );
            if( isLocked( ) )
            {
                text.append( " A tela está travada." );
            }
        }
        if( LockService.isBusy( ) )
        {
            text.append( " Estou pedindo a senha para alguém." );
        }
        return text.toString( );
    }

    private static long uptimeMillis( )
    {
        if( Platform.isWindows( ) )
        {
            return com.sun.jna.platform.win32.Kernel32.INSTANCE.GetTickCount64( );
        }
        return java.lang.management.ManagementFactory.getRuntimeMXBean( ).getUptime( );
    }

    /** The Windows lock screen is shown while LogonUI.exe runs. */
    private static boolean isLocked( )
    {
        return ProcessHandle.allProcesses( ).anyMatch( process -> process.info( ).command( )
                .map( command -> command.toLowerCase( java.util.Locale.ROOT ).endsWith( "logonui.exe" ) ).orElse( false ) );
    }

    static String duration( final long millis )
    {
        final long minutes = millis / 60_000;
        if( minutes < 60 )
        {
            return minutes <= 1 ? "1 minuto" : minutes + " minutos";
        }
        final long hours = minutes / 60;
        if( hours < 48 )
        {
            final long rest = minutes % 60;
            return hours + ( hours == 1 ? " hora" : " horas" ) + ( rest == 0 ? "" : " e " + rest + " min" );
        }
        return ( hours / 24 ) + " dias";
    }
}
