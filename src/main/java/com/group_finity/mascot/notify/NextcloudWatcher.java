package com.group_finity.mascot.notify;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Polls the Nextcloud notifications API and announces new notifications.
 */
final class NextcloudWatcher
{
    private static final Logger log = Logger.getLogger( NextcloudWatcher.class.getName( ) );

    /** More new notifications than this at once are announced as one summary. */
    private static final int MAX_SEPARATE = 3;

    private final String baseUrl;
    private final String authorization;
    private final int pollSeconds;
    private final boolean summaryOnStart;
    private final NotificationCenter center;
    private final HttpClient http = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 15 ) ).build( );
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor( r ->
    {
        final Thread thread = new Thread( r, "Shimeji Nextcloud watcher" );
        thread.setDaemon( true );
        return thread;
    } );

    private final Set<Long> seen = new HashSet<>( );
    private boolean firstPoll = true;
    private boolean reportedError = false;

    NextcloudWatcher( final NotifyConfig config, final NotificationCenter center )
    {
        String url = config.get( "nextcloud.url", "" );
        while( url.endsWith( "/" ) )
        {
            url = url.substring( 0, url.length( ) - 1 );
        }
        this.baseUrl = url;
        final String credentials = config.get( "nextcloud.user", "" ) + ":" + config.get( "nextcloud.appPassword", "" );
        this.authorization = "Basic " + Base64.getEncoder( ).encodeToString( credentials.getBytes( StandardCharsets.UTF_8 ) );
        this.pollSeconds = Math.max( 15, config.getInt( "nextcloud.pollSeconds", 60 ) );
        this.summaryOnStart = config.getBoolean( "nextcloud.summaryOnStart", true );
        this.center = center;
    }

    static boolean isConfigured( final NotifyConfig config )
    {
        return !config.get( "nextcloud.url", "" ).isEmpty( ) && !config.get( "nextcloud.user", "" ).isEmpty( )
               && !config.get( "nextcloud.appPassword", "" ).isEmpty( );
    }

    void start( )
    {
        scheduler.scheduleWithFixedDelay( this::poll, 5, pollSeconds, TimeUnit.SECONDS );
        log.log( Level.INFO, "Watching Nextcloud notifications at {0}", baseUrl );
    }

    void stop( )
    {
        scheduler.shutdownNow( );
    }

    private void poll( )
    {
        try
        {
            final HttpRequest request = HttpRequest.newBuilder( URI.create( baseUrl + "/ocs/v2.php/apps/notifications/api/v2/notifications?format=json" ) )
                                                   .timeout( Duration.ofSeconds( 30 ) )
                                                   .header( "Authorization", authorization )
                                                   .header( "OCS-APIRequest", "true" )
                                                   .header( "Accept", "application/json" )
                                                   .GET( )
                                                   .build( );
            final HttpResponse<String> response = http.send( request, HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
            if( response.statusCode( ) == 401 )
            {
                reportOnce( "Não consegui entrar na intranet", "Confira o usuário e a senha de app em notify.properties." );
                return;
            }
            if( response.statusCode( ) != 200 )
            {
                log.log( Level.WARNING, "Nextcloud answered HTTP {0}", response.statusCode( ) );
                return;
            }
            reportedError = false;
            handle( JsonParser.parseString( response.body( ) ).getAsJsonObject( ).getAsJsonObject( "ocs" ).getAsJsonArray( "data" ) );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final Exception e )
        {
            log.log( Level.WARNING, "Could not read Nextcloud notifications", e );
        }
    }

    private void handle( final Iterable<JsonElement> data )
    {
        final List<JsonObject> fresh = new ArrayList<>( );
        int total = 0;
        for( final JsonElement element : data )
        {
            total++;
            final JsonObject item = element.getAsJsonObject( );
            if( seen.add( item.get( "notification_id" ).getAsLong( ) ) )
            {
                fresh.add( item );
            }
        }

        if( firstPoll )
        {
            // Do not replay everything that was already there before Shimeji started
            firstPoll = false;
            if( summaryOnStart && total > 0 )
            {
                center.post( new Notification( "nextcloud", "Intranet",
                                               total == 1 ? "Você tem 1 notificação não lida." : "Você tem " + total + " notificações não lidas.",
                                               openLink( null ), 0 ) );
            }
            return;
        }

        if( fresh.size( ) > MAX_SEPARATE )
        {
            center.post( new Notification( "nextcloud", "Notificações novas na intranet",
                                           fresh.size( ) + " notificações novas.", openLink( null ), 0 ) );
            return;
        }
        for( final JsonObject item : fresh )
        {
            final String subject = text( item, "subject" );
            final String message = text( item, "message" );
            final String app = text( item, "app" );
            center.post( new Notification( "nextcloud", "Notificação nova na intranet" + ( app.isEmpty( ) ? "" : " (" + app + ")" ),
                                           message.isEmpty( ) ? subject : subject + "\n" + message,
                                           openLink( text( item, "link" ) ), 0 ) );
        }
    }

    private Runnable openLink( final String link )
    {
        final String target;
        if( link == null || link.isEmpty( ) )
        {
            target = baseUrl + "/apps/dashboard/";
        }
        else if( link.startsWith( "http://" ) || link.startsWith( "https://" ) )
        {
            target = link;
        }
        else
        {
            target = baseUrl + ( link.startsWith( "/" ) ? "" : "/" ) + link;
        }
        return ( ) -> NotifyServer.openInBrowser( URI.create( target ) );
    }

    private void reportOnce( final String title, final String message )
    {
        log.warning( title + ": " + message );
        if( !reportedError )
        {
            reportedError = true;
            center.post( new Notification( "nextcloud", title, message, null, 0 ) );
        }
    }

    private static String text( final JsonObject item, final String key )
    {
        final JsonElement value = item.get( key );
        return value == null || value.isJsonNull( ) ? "" : value.getAsString( ).strip( );
    }
}
