package com.group_finity.mascot.notify;

import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

/**
 * Says who wrote to you on WhatsApp, also while it is minimized. Reads only the notifications
 * that WhatsApp shows in Windows (whatsapp-watch.ps1): its notifications must be on.
 */
final class WhatsAppWatcher
{
    private static final Logger log = Logger.getLogger( WhatsAppWatcher.class.getName( ) );

    /** What Windows keeps about WhatsApp's notifications (Settings > System > Notifications > WhatsApp). */
    private static final String SETTINGS = "Software\\Microsoft\\Windows\\CurrentVersion\\Notifications\\Settings\\5319275A.WhatsAppDesktop_cv1g1gvanyjgm!App";

    private final Path script;
    private final boolean showText;
    private final NotificationCenter center;
    private volatile boolean running = true;
    private volatile Process process;
    private String lastError = "";
    private boolean offSaid;

    WhatsAppWatcher( final NotifyConfig config, final NotificationCenter center ) throws IOException
    {
        script = config.getDir( ).resolve( "whatsapp-watch.ps1" );
        try( InputStream in = WhatsAppWatcher.class.getResourceAsStream( "whatsapp-watch.ps1" ) )
        {
            Files.copy( in, script, StandardCopyOption.REPLACE_EXISTING );
        }
        showText = config.getBoolean( "whatsapp.mostrarTexto", true );
        this.center = center;
    }

    /**
     * Shows or hides the banner of WhatsApp in Windows, so that only the mascot tells about the
     * messages. Hidden, the notification still goes to the notification centre, where it is read.
     */
    static void setBanner( final boolean visible )
    {
        if( !Platform.isWindows( ) )
        {
            return;
        }
        try
        {
            if( !visible )
            {
                Advapi32Util.registryCreateKey( WinReg.HKEY_CURRENT_USER, SETTINGS );
                Advapi32Util.registrySetIntValue( WinReg.HKEY_CURRENT_USER, SETTINGS, "ShowBanner", 0 );
            }
            else if( Advapi32Util.registryValueExists( WinReg.HKEY_CURRENT_USER, SETTINGS, "ShowBanner" ) )
            {
                Advapi32Util.registryDeleteValue( WinReg.HKEY_CURRENT_USER, SETTINGS, "ShowBanner" );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "Could not change the WhatsApp banner of Windows", e );
        }
    }

    void start( )
    {
        final Thread thread = new Thread( this::run, "Shimeji WhatsApp watcher" );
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
                final Process started = new ProcessBuilder( "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                                                            "-File", script.toString( ), "-ParentPid", String.valueOf( ProcessHandle.current( ).pid( ) ) )
                        .redirectError( ProcessBuilder.Redirect.DISCARD ).start( );
                process = started;
                if( !running )
                {
                    started.destroy( ); // switched off while starting
                }
                try( BufferedReader reader = new BufferedReader( new InputStreamReader( started.getInputStream( ), StandardCharsets.UTF_8 ) ) )
                {
                    for( String line; ( line = reader.readLine( ) ) != null; )
                    {
                        handle( line );
                    }
                }
                final int exit = started.waitFor( );
                if( exit == 3 && !offSaid )
                {
                    offSaid = true; // once; it starts by itself when they are switched on
                    center.post( new Notification( "assistente", "As notificações do Windows estão desligadas.",
                            "Sem elas eu não vejo quem fala com você no WhatsApp. Ligue em Configurações > Sistema > Notificações.", null, 20 ) );
                }
                if( exit == 2 )
                {
                    center.post( new Notification( "assistente", "Não consigo ver os avisos do WhatsApp.",
                            "No Windows: Configurações > Privacidade e segurança > Notificações, e deixe os aplicativos acessarem.", null, 20 ) );
                    return;
                }
                Thread.sleep( 30_000 );
            }
            catch( final InterruptedException e )
            {
                Thread.currentThread( ).interrupt( );
                return;
            }
            catch( final IOException e )
            {
                if( running )
                {
                    log.log( Level.WARNING, "WhatsApp watcher stopped", e );
                }
                return;
            }
        }
    }

    private void handle( final String line )
    {
        try
        {
            final JsonObject event = JsonParser.parseString( line ).getAsJsonObject( );
            final String text = event.get( "text" ).getAsString( );
            switch( event.get( "type" ).getAsString( ) )
            {
                case "message" ->
                {
                    // The bubble has the icon of WhatsApp: the name of the person or of the group is enough.
                    // WhatsApp puts "~ " before who is not in the contacts
                    final String said = text.replaceAll( "(?m)^~\\s*", "" );
                    center.post( new Notification( "whatsapp", event.get( "from" ).getAsString( ).replaceFirst( "^~\\s*", "" ),
                            !showText ? "" : said.length( ) > 300 ? said.substring( 0, 300 ) + "..." : said, WhatsAppWatcher::open, 15 ) );
                }
                case "error" ->
                {
                    if( !text.equals( lastError ) )
                    {
                        log.log( Level.WARNING, "WhatsApp watcher: {0}", text );
                        lastError = text;
                    }
                }
                default -> log.log( Level.INFO, "WhatsApp watcher: {0}", text );
            }
        }
        catch( final RuntimeException e )
        {
            log.log( Level.FINE, "Ignoring output from the WhatsApp script" );
        }
    }

    private static void open( )
    {
        try
        {
            Desktop.getDesktop( ).browse( URI.create( "whatsapp://" ) );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not open WhatsApp", e );
        }
    }
}
