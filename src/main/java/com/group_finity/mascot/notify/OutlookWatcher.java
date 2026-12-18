package com.group_finity.mascot.notify;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.jna.Platform;

/**
 * Announces new e-mails and upcoming calendar events from the classic desktop Outlook.
 * The reading is done by a PowerShell script (Outlook's automation interface is COM),
 * which this class keeps running and listens to.
 */
final class OutlookWatcher
{
    private static final Logger log = Logger.getLogger( OutlookWatcher.class.getName( ) );

    private final Path script;
    private final int pollSeconds;
    private final int reminderMinutes;
    private final boolean mail;
    private final NotificationCenter center;
    private volatile boolean running = true;
    private volatile Process process;

    OutlookWatcher( final NotifyConfig config, final NotificationCenter center ) throws IOException
    {
        this.script = config.getDir( ).resolve( "outlook-watch.ps1" );
        // Always refresh the script, so it matches this version of Shimeji-ee
        try( InputStream in = OutlookWatcher.class.getResourceAsStream( "outlook-watch.ps1" ) )
        {
            Files.copy( in, script, StandardCopyOption.REPLACE_EXISTING );
        }
        this.pollSeconds = Math.max( 10, config.getInt( "outlook.pollSeconds", 30 ) );
        this.reminderMinutes = Math.max( 0, config.getInt( "outlook.reminderMinutes", 10 ) );
        this.mail = config.getBoolean( "outlook.mail", true );
        this.center = center;
    }

    static boolean isSupported( )
    {
        return Platform.isWindows( );
    }

    void start( )
    {
        final Thread thread = new Thread( this::run, "Shimeji Outlook watcher" );
        thread.setDaemon( true );
        thread.start( );
    }

    void stop( )
    {
        running = false;
        final Process current = process;
        if( current != null )
        {
            current.destroy( );
        }
    }

    private void run( )
    {
        while( running )
        {
            try
            {
                process = powershell( List.of( "-PollSeconds", String.valueOf( pollSeconds ),
                                               "-ReminderMinutes", String.valueOf( reminderMinutes ),
                                               "-Mail", mail ? "1" : "0",
                                               "-ParentPid", String.valueOf( ProcessHandle.current( ).pid( ) ) ) );
                try( BufferedReader reader = new BufferedReader( new InputStreamReader( process.getInputStream( ), StandardCharsets.UTF_8 ) ) )
                {
                    String line;
                    while( ( line = reader.readLine( ) ) != null )
                    {
                        handle( line.strip( ) );
                    }
                }
                final int exit = process.waitFor( );
                if( running )
                {
                    log.log( Level.WARNING, "Outlook watcher script stopped (exit code {0}); restarting in 30 s", exit );
                }
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
            catch( final IOException | RuntimeException e )
            {
                log.log( Level.WARNING, "Outlook watcher failed; restarting in 30 s", e );
            }

            try
            {
                Thread.sleep( 30_000 );
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
        }
    }

    private void handle( final String line )
    {
        if( !line.startsWith( "{" ) )
        {
            return;
        }
        final JsonObject event;
        try
        {
            event = JsonParser.parseString( line ).getAsJsonObject( );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Ignoring output from the Outlook script: {0}", line );
            return;
        }

        switch( text( event, "type" ) )
        {
            case "mail" ->
            {
                final String from = text( event, "from" );
                final String subject = text( event, "subject" );
                center.post( new Notification( "outlook", from.isEmpty( ) ? "E-mail novo" : from,
                                               subject.isEmpty( ) ? "(sem assunto)" : subject,
                                               ( ) -> MailWindow.show( from, subject, text( event, "when" ), text( event, "body" ),
                                                                       open( text( event, "id" ) ), null ), 0 ) );
            }
            case "event" ->
            {
                final int minutes = event.get( "minutes" ).getAsInt( );
                final String when = minutes <= 0 ? "Começando agora" : minutes == 1 ? "Em 1 minuto" : "Em " + minutes + " minutos";
                final String location = text( event, "location" );
                final String subject = text( event, "subject" );
                center.post( new Notification( "calendar", subject.isEmpty( ) ? "Evento" : subject,
                                               when + ", às " + text( event, "start" ) + ( location.isEmpty( ) ? "" : "\n" + location ),
                                               open( text( event, "id" ) ), 30 ) );
            }
            case "status" -> log.log( Level.INFO, "Outlook watcher: {0}", text( event, "text" ) );
            case "error" -> log.log( Level.WARNING, "Outlook watcher: {0}", text( event, "text" ) );
            default -> log.log( Level.FINE, "Unknown line from the Outlook script: {0}", line );
        }
    }

    /** Click action: open the e-mail or event in Outlook. */
    private Runnable open( final String entryId )
    {
        if( entryId.isEmpty( ) )
        {
            return null;
        }
        return ( ) ->
        {
            try
            {
                powershell( List.of( "-Open", entryId ) );
            }
            catch( final IOException e )
            {
                log.log( Level.WARNING, "Could not open the Outlook item", e );
            }
        };
    }

    private Process powershell( final List<String> arguments ) throws IOException
    {
        final List<String> command = new java.util.ArrayList<>( List.of( "powershell.exe", "-NoProfile", "-NonInteractive",
                                                                         "-ExecutionPolicy", "Bypass", "-File", script.toString( ) ) );
        command.addAll( arguments );
        return new ProcessBuilder( command ).redirectError( ProcessBuilder.Redirect.DISCARD ).start( );
    }

    private static String text( final JsonObject object, final String key )
    {
        final JsonElement value = object.get( key );
        return value == null || value.isJsonNull( ) ? "" : value.getAsString( );
    }
}
