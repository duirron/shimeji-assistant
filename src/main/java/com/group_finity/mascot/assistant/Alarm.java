package com.group_finity.mascot.assistant;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.openpnp.capture.CaptureDevice;
import org.openpnp.capture.CaptureFormat;
import org.openpnp.capture.CaptureStream;
import org.openpnp.capture.OpenPnpCapture;

import com.group_finity.mascot.notify.NotifyConfig;

/**
 * When someone gets the lock password wrong: takes a webcam picture (trava.foto=true),
 * kept only on this computer for a few days, and warns your phone through ntfy
 * (celular.ntfy, for example a topic on an ntfy server in your Coolify). When you come
 * back and type the right password, the shimeji tells you about the attempts.
 */
public final class Alarm
{
    private static final Logger log = Logger.getLogger( Alarm.class.getName( ) );
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern( "yyyy-MM-dd_HH-mm-ss" );
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern( "HH:mm" );
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor( r ->
    {
        final Thread thread = new Thread( r, "Shimeji lock alarm" );
        thread.setDaemon( true );
        return thread;
    } );

    private static int failures = 0;
    private static LocalDateTime firstFailure;
    private static Path lastPhoto;

    private Alarm( )
    {
    }

    /** Someone typed a wrong password. Never blocks. */
    public static synchronized void wrongPassword( )
    {
        failures++;
        if( firstFailure == null )
        {
            firstFailure = LocalDateTime.now( );
        }
        final LocalDateTime when = LocalDateTime.now( );
        WORKER.execute( ( ) -> handle( when ) );
    }

    /** The right password was typed: the shimeji tells about the wrong attempts, if any. */
    public static synchronized void rightPassword( )
    {
        if( failures == 0 )
        {
            return;
        }
        final String times = failures == 1 ? "1 vez" : failures + " vezes";
        final String photo = lastPhoto == null ? "" : "\nTirei foto: " + lastPhoto.getParent( );
        Assistant.say( "Enquanto você estava fora, erraram a senha " + times + ".",
                       "A primeira às " + firstFailure.format( HOUR ) + "." + photo );
        failures = 0;
        firstFailure = null;
        lastPhoto = null;
    }

    private static void handle( final LocalDateTime when )
    {
        try
        {
            final NotifyConfig config = NotifyConfig.load( );
            Path photo = null;
            if( config.getBoolean( "trava.foto", false ) )
            {
                photo = takePhoto( config.getDir( ).resolve( "fotos" ), when, config.getInt( "trava.foto.dias", 7 ) );
                synchronized( Alarm.class )
                {
                    if( photo != null )
                    {
                        lastPhoto = photo;
                    }
                }
            }
            final String ntfy = config.get( "celular.ntfy", "" );
            if( !ntfy.isEmpty( ) )
            {
                final String computer = config.get( "servidor.nome", "computador" );
                warnPhone( ntfy, config.get( "celular.ntfy.token", "" ),
                           "Alguém errou a senha no computador \"" + computer + "\" às " + when.format( HOUR ) + ".", photo );
            }
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Lock alarm failed", e );
        }
    }

    private static Path takePhoto( final Path dir, final LocalDateTime when, final int keepDays )
    {
        OpenPnpCapture capture = null;
        try
        {
            Files.createDirectories( dir );
            deleteOld( dir, keepDays );
            capture = new OpenPnpCapture( );
            final List<CaptureDevice> devices = capture.getDevices( );
            if( devices.isEmpty( ) )
            {
                log.info( "No webcam for the lock picture" );
                return null;
            }
            final CaptureDevice camera = devices.get( 0 );
            final CaptureFormat format = smallest( camera.getFormats( ) );
            final CaptureStream stream = camera.openStream( format );
            try
            {
                // The first frames are dark while the camera adjusts its exposure
                BufferedImage image = null;
                final long until = System.currentTimeMillis( ) + 2500;
                while( System.currentTimeMillis( ) < until )
                {
                    if( stream.hasNewFrame( ) )
                    {
                        image = stream.capture( );
                    }
                    Thread.sleep( 50 );
                }
                if( image == null )
                {
                    return null;
                }
                final Path file = dir.resolve( when.format( FILE_TIME ) + ".jpg" );
                ImageIO.write( image, "jpg", file.toFile( ) );
                log.log( Level.INFO, "Lock picture saved: {0}", file );
                return file;
            }
            finally
            {
                stream.close( );
            }
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            return null;
        }
        catch( final Exception | LinkageError e )
        {
            log.log( Level.WARNING, "Could not take the lock picture", e );
            return null;
        }
        finally
        {
            if( capture != null )
            {
                capture.close( );
            }
        }
    }

    /** A format around 640 pixels wide: enough to see a face, small to send. */
    private static CaptureFormat smallest( final List<CaptureFormat> formats )
    {
        CaptureFormat best = formats.get( 0 );
        for( final CaptureFormat format : formats )
        {
            final int width = format.getFormatInfo( ).width;
            if( Math.abs( width - 640 ) < Math.abs( best.getFormatInfo( ).width - 640 ) )
            {
                best = format;
            }
        }
        return best;
    }

    private static void deleteOld( final Path dir, final int keepDays ) throws IOException
    {
        final long limit = System.currentTimeMillis( ) - Math.max( 1, keepDays ) * 86_400_000L;
        try( Stream<Path> files = Files.list( dir ) )
        {
            files.filter( file -> file.toString( ).endsWith( ".jpg" ) ).forEach( file ->
            {
                try
                {
                    if( Files.getLastModifiedTime( file ).toMillis( ) < limit )
                    {
                        Files.delete( file );
                    }
                }
                catch( final IOException e )
                {
                    log.log( Level.FINE, "Could not delete " + file, e );
                }
            } );
        }
    }

    /** Header values must be ASCII: ntfy reads RFC 2047 encoded words. */
    private static String encoded( final String text )
    {
        return "=?UTF-8?B?" + java.util.Base64.getEncoder( ).encodeToString( text.getBytes( StandardCharsets.UTF_8 ) ) + "?=";
    }

    /** ntfy: a POST with the text; with a picture, a PUT with the picture and the text in the Message header. */
    private static void warnPhone( final String topicUrl, final String token, final String text, final Path photo )
    {
        try
        {
            final HttpClient http = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).build( );
            final HttpRequest.Builder request = HttpRequest.newBuilder( URI.create( topicUrl ) )
                    .timeout( Duration.ofSeconds( 30 ) )
                    .header( "Title", "Shimeji: senha errada" )
                    .header( "Priority", "high" )
                    .header( "Tags", "warning" );
            if( !token.isEmpty( ) )
            {
                request.header( "Authorization", "Bearer " + token );
            }
            if( photo != null )
            {
                request.header( "Filename", photo.getFileName( ).toString( ) )
                       .header( "Message", encoded( text ) )
                       .PUT( HttpRequest.BodyPublishers.ofFile( photo ) );
            }
            else
            {
                request.POST( HttpRequest.BodyPublishers.ofString( text, StandardCharsets.UTF_8 ) );
            }
            final HttpResponse<Void> response = http.send( request.build( ), HttpResponse.BodyHandlers.discarding( ) );
            if( response.statusCode( ) >= 300 )
            {
                log.log( Level.WARNING, "ntfy answered {0}", response.statusCode( ) );
            }
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not warn the phone", e );
        }
    }
}
