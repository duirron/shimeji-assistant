package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The Aizen on the Windows lock screen. Only the system can draw there, so it is done by a small
 * service of its own (integrations/bloqueio), installed in Program Files when the person asks for it
 * and Windows asks for the administrator. Here it is only put in and taken out.
 */
final class LockScreen
{
    private static final Logger log = Logger.getLogger( LockScreen.class.getName( ) );
    private static final int CANCELLED = 3;

    private LockScreen( )
    {
    }

    /** Whether this package came with the service (see build.cmd). */
    static boolean isAvailable( )
    {
        return Files.isRegularFile( program( ) );
    }

    private static Path program( )
    {
        return Path.of( "bloqueio", "AizenBloqueio.exe" ).toAbsolutePath( );
    }

    static String install( )
    {
        return switch( run( "instalar" ) )
        {
            case 0 -> "Pronto! Aperte Windows+L: eu apareço lá na tela de bloqueio.";
            case CANCELLED -> "Sem a permissão de administrador o Windows não me deixa ficar lá.";
            default -> "Não consegui ficar na tela de bloqueio. O antivírus pode ter barrado: veja nele se aparece o AizenBloqueio.";
        };
    }

    static String remove( )
    {
        if( !Files.exists( Path.of( System.getenv( "ProgramFiles" ), "Aizen", "AizenBloqueio.exe" ) ) )
        {
            return "Eu não estou na tela de bloqueio.";
        }
        return switch( run( "remover" ) )
        {
            case 0 -> "Saí da tela de bloqueio.";
            case CANCELLED -> "Sem a permissão de administrador não consigo sair de lá.";
            default -> "Não consegui sair da tela de bloqueio.";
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
            log.log( Level.INFO, "Lock screen, {0}: {1}", new Object[ ] { mode, code } );
            return code;
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not change the lock screen", e );
            return 1;
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return 1;
        }
    }
}
