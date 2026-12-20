package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.jna.Native;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

/**
 * The remote screen while Windows is locked, as AnyDesk does. The password screen belongs to the
 * system, so a small service of its own (integrations/telatravada), installed in Program Files when the
 * person asks for it, copies its picture and passes on mouse and keyboard. Here it is put in, taken out,
 * and talked to through its pipe, which only the person signed in here can open and which only answers
 * while the computer is locked.
 */
final class LockedScreen
{
    private static final Logger log = Logger.getLogger( LockedScreen.class.getName( ) );
    private static final int CANCELLED = 3;
    private static final int VERSION = 1;

    private interface Kernel extends StdCallLibrary
    {
        Kernel INSTANCE = Native.load( "kernel32", Kernel.class, W32APIOptions.DEFAULT_OPTIONS );

        boolean ProcessIdToSessionId( int pid, IntByReference session );
    }

    /** The pipe, while the computer is locked and the helper answers. */
    private static RandomAccessFile pipe;
    /** The last picture came from the lock screen: mouse and keyboard go there too. */
    private static volatile boolean inUse;
    private static byte[ ] buffer = new byte[ 0 ];

    private LockedScreen( )
    {
    }

    /** Whether this package came with the service (see build.cmd). */
    static boolean isAvailable( )
    {
        return Files.isRegularFile( program( ) );
    }

    static boolean isInstalled( )
    {
        return Files.isRegularFile( Path.of( System.getenv( "ProgramFiles" ), "Aizen", "AizenTelaTravada.exe" ) );
    }

    private static Path program( )
    {
        return Path.of( "telatravada", "AizenTelaTravada.exe" ).toAbsolutePath( );
    }

    static String install( )
    {
        return switch( run( "instalar" ) )
        {
            case 0 -> "Pronto! Agora, com o computador travado, quem acessa esta tela de outro computador vê a tela de senha e pode digitar nela.";
            case CANCELLED -> "Sem a permissão de administrador o Windows não deixa ninguém ver a tela travada.";
            default -> "Não consegui instalar. O antivírus pode ter barrado: veja nele se aparece o AizenTelaTravada.";
        };
    }

    static String remove( )
    {
        if( !isInstalled( ) && !Files.exists( Path.of( System.getenv( "ProgramFiles" ), "Aizen", "AizenBloqueio.exe" ) ) )
        {
            return "O acesso com a tela travada já está desligado.";
        }
        return switch( run( "remover" ) )
        {
            case 0 -> "Desliguei o acesso com a tela travada.";
            case CANCELLED -> "Sem a permissão de administrador não consigo tirar.";
            default -> "Não consegui tirar o acesso com a tela travada.";
        };
    }

    private static int run( final String mode )
    {
        final Path program = program( );
        if( !Files.isRegularFile( program ) )
        {
            log.log( Level.WARNING, "{0} is missing", program );
            return 1;
        }
        try
        {
            final int code = new ProcessBuilder( program.toString( ), mode ).start( ).waitFor( );
            log.log( Level.INFO, "Locked screen access, {0}: {1}", new Object[ ] { mode, code } );
            return code;
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not change the locked screen access", e );
            return 1;
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return 1;
        }
    }

    static boolean inUse( )
    {
        return inUse;
    }

    /** The normal screen is back: mouse and keyboard go there again. */
    static synchronized void back( )
    {
        inUse = false;
        close( );
    }

    /**
     * Copies a monitor from the lock screen into pixels of 0xRRGGBB (width * height).
     *
     * @return false when it is not installed, the computer is not locked or Windows does not let it
     */
    static synchronized boolean grab( final ScreenGrabber.Monitor monitor, final int width, final int height, final boolean fast, final int[ ] into )
    {
        if( !isInstalled( ) || !connect( ) )
        {
            return false;
        }
        try
        {
            send( 1, monitor.left( ), monitor.top( ), monitor.width( ), monitor.height( ), width, height, fast ? 1 : 0 );
            if( readInt( ) != 1 )
            {
                return false;
            }
            final int size = width * height * 4;
            if( buffer.length != size )
            {
                buffer = new byte[ size ];
            }
            pipe.readFully( buffer );
            ByteBuffer.wrap( buffer ).order( ByteOrder.LITTLE_ENDIAN ).asIntBuffer( ).get( into, 0, width * height );
            inUse = true;
            return true;
        }
        catch( final IOException e )
        {
            close( ); // unlocked: the helper is gone
            return false;
        }
    }

    /** One mouse (kind 0) or keyboard (kind 1) event, with the fields of Windows' INPUT. */
    static synchronized boolean input( final int kind, final int a, final int b, final int data, final int flags )
    {
        if( pipe == null )
        {
            return false;
        }
        try
        {
            send( 2, kind, a, b, data, flags );
            return readInt( ) == 1;
        }
        catch( final IOException e )
        {
            close( );
            return false;
        }
    }

    private static boolean connect( )
    {
        if( pipe != null )
        {
            return true;
        }
        final IntByReference session = new IntByReference( );
        if( !Kernel.INSTANCE.ProcessIdToSessionId( (int)ProcessHandle.current( ).pid( ), session ) )
        {
            return false;
        }
        try
        {
            pipe = new RandomAccessFile( "\\\\.\\pipe\\AizenTelaTravada-" + session.getValue( ), "rw" );
            if( readInt( ) != VERSION )
            {
                close( );
                return false;
            }
            log.info( "Remote screen: on the lock screen" );
            return true;
        }
        catch( final IOException e )
        {
            close( ); // not locked, or the service is not running
            return false;
        }
    }

    private static void close( )
    {
        if( pipe != null )
        {
            try
            {
                pipe.close( );
            }
            catch( final IOException e )
            {
                // gone already
            }
            pipe = null;
        }
    }

    private static void send( final int... numbers ) throws IOException
    {
        final ByteBuffer out = ByteBuffer.allocate( numbers.length * 4 ).order( ByteOrder.LITTLE_ENDIAN );
        for( final int number : numbers )
        {
            out.putInt( number );
        }
        pipe.write( out.array( ) );
    }

    private static int readInt( ) throws IOException
    {
        final byte[ ] four = new byte[ 4 ];
        pipe.readFully( four );
        return ByteBuffer.wrap( four ).order( ByteOrder.LITTLE_ENDIAN ).getInt( );
    }
}
