package com.group_finity.mascot.assistant;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.jna.Platform;

/** Today's Outlook calendar (classic desktop Outlook, through a PowerShell script). */
final class Agenda
{
    private static final Logger log = Logger.getLogger( Agenda.class.getName( ) );

    private record Event( String start, String end, int minutes, String subject, String location, boolean allDay )
    {
    }

    private final Path script;

    Agenda( final Path dir )
    {
        this.script = dir.resolve( "outlook-agenda.ps1" );
    }

    String today( )
    {
        final List<Event> events = new ArrayList<>( );
        final String error = read( events );
        if( error != null )
        {
            return error;
        }
        if( events.isEmpty( ) )
        {
            return "Sua agenda está livre pelo resto do dia.";
        }
        final StringBuilder text = new StringBuilder( events.size( ) == 1 ? "Hoje ainda tem 1 compromisso:" : "Hoje ainda tem " + events.size( ) + " compromissos:" );
        for( final Event event : events )
        {
            text.append( "\n• " ).append( event.allDay( ) ? "o dia todo" : event.start( ) ).append( " — " ).append( event.subject( ) );
        }
        return text.toString( );
    }

    String next( )
    {
        final List<Event> events = new ArrayList<>( );
        final String error = read( events );
        if( error != null )
        {
            return error;
        }
        for( final Event event : events )
        {
            if( event.allDay( ) || event.minutes( ) < -1 )
            {
                continue; // already started
            }
            final String when = event.minutes( ) <= 1 ? "agora" : event.minutes( ) < 60 ? "em " + event.minutes( ) + " minutos" : "às " + event.start( );
            final String where = event.location( ) == null || event.location( ).isBlank( ) ? "" : " (" + event.location( ) + ")";
            return "Sua próxima reunião é " + when + ": " + event.subject( ) + where + ".";
        }
        return "Não tem mais reunião hoje.";
    }

    /** @return an answer to say when the calendar could not be read, or null */
    private String read( final List<Event> events )
    {
        if( !Platform.isWindows( ) )
        {
            return "A agenda só funciona com o Outlook no Windows.";
        }
        try
        {
            try( InputStream in = Agenda.class.getResourceAsStream( "outlook-agenda.ps1" ) )
            {
                Files.copy( in, script, StandardCopyOption.REPLACE_EXISTING );
            }
            // The answer goes to a file: if Outlook hangs (a dialog box), the wait still ends
            final Path output = Files.createTempFile( "aizen-agenda", ".txt" );
            final Process process = new ProcessBuilder( "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                                                        "-File", script.toString( ) ).redirectErrorStream( true ).redirectOutput( output.toFile( ) ).start( );
            final boolean ended = process.waitFor( 20, TimeUnit.SECONDS );
            if( !ended )
            {
                process.destroyForcibly( );
            }
            final List<String> lines;
            try
            {
                lines = Files.readAllLines( output, StandardCharsets.UTF_8 );
            }
            finally
            {
                Files.deleteIfExists( output );
            }
            if( !ended || process.exitValue( ) != 0 || lines.stream( ).anyMatch( line -> !line.isBlank( ) && !line.startsWith( "{" ) ) )
            {
                log.log( Level.WARNING, "Could not read the Outlook calendar: {0}", String.join( " ", lines ) );
                return "Não consegui ler sua agenda.";
            }
            {
                for( final String line : lines )
                {
                    if( line.isBlank( ) )
                    {
                        continue;
                    }
                    final JsonObject json = JsonParser.parseString( line ).getAsJsonObject( );
                    if( json.has( "error" ) )
                    {
                        return "O Outlook não está aberto, então não consigo ver sua agenda.";
                    }
                    events.add( new Event( string( json, "start" ), string( json, "end" ), json.get( "minutes" ).getAsInt( ),
                                           string( json, "subject" ), string( json, "location" ), json.get( "allDay" ).getAsBoolean( ) ) );
                }
            }
            return null;
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not read the Outlook calendar", e );
            return "Não consegui ler sua agenda.";
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return "Não consegui ler sua agenda.";
        }
    }

    private static String string( final JsonObject json, final String key )
    {
        return json.has( key ) && !json.get( key ).isJsonNull( ) ? json.get( key ).getAsString( ) : "";
    }
}
