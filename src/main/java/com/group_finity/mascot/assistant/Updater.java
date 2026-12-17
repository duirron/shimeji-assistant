package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.swing.SwingUtilities;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.lock.LockService;
import com.group_finity.mascot.notify.NotifyConfig;
import com.sun.jna.Platform;

/**
 * Installs by itself the newest version published on your server (atualizar.sozinho, on by
 * default). A version is installed only if it is newer and signed with the private key that
 * stays on the computer where the versions are made (see {@link Publisher}): the server
 * alone cannot make the Aizens install anything.
 *
 * A script closes Shimeji-ee, copies the new files and opens it again. If the new version
 * does not open, the script puts the previous one back, and that version is not tried again.
 */
final class Updater
{
    private static final Logger log = Logger.getLogger( Updater.class.getName( ) );

    private static final long MAX_UNPACKED = 800L * 1024 * 1024;
    private static final AtomicBoolean WORKING = new AtomicBoolean( );
    private static volatile long lastTry;
    private static String build;

    /** A version on the server. */
    record Version( String number, String sha256, String signature, String notes )
    {
    }

    private Updater( )
    {
    }

    /** The number of this version (its build time, yyyyMMddHHmmss), or "0" when not run from the jar. */
    static synchronized String currentBuild( )
    {
        if( build == null )
        {
            build = "0";
            try( JarFile jar = new JarFile( Path.of( Updater.class.getProtectionDomain( ).getCodeSource( ).getLocation( ).toURI( ) ).toFile( ) ) )
            {
                final String number = jar.getManifest( ).getMainAttributes( ).getValue( "Aizen-Build" );
                if( number != null && number.matches( "\\d{14}" ) )
                {
                    build = number;
                }
            }
            catch( final Exception e )
            {
                log.log( Level.FINE, "No build number", e );
            }
        }
        return build;
    }

    /** The folder of the installed Shimeji-ee, or null when this one runs from somewhere else (while being made). */
    private static Path installed( )
    {
        final String local = System.getenv( "LOCALAPPDATA" );
        if( !Platform.isWindows( ) || local == null )
        {
            return null;
        }
        final Path folder = Path.of( local, "Shimeji-ee" );
        try
        {
            return Files.isRegularFile( folder.resolve( "Shimeji-ee.exe" ) ) && Files.isSameFile( folder, Path.of( "" ).toAbsolutePath( ) ) ? folder : null;
        }
        catch( final IOException e )
        {
            return null;
        }
    }

    /** This version opened well: the script that installed it can stop watching. Returns true right after an update. */
    static boolean started( final Path settings )
    {
        try
        {
            final Path waiting = settings.resolve( "atualizacao-nova" );
            if( Files.exists( waiting ) && Files.readString( waiting ).strip( ).equals( currentBuild( ) ) )
            {
                Files.delete( waiting );
                return true;
            }
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not confirm the update", e );
        }
        return false;
    }

    /** The version, as the shimeji says it. */
    static String describe( )
    {
        if( currentBuild( ).equals( "0" ) )
        {
            return "Estou rodando direto do projeto, sem versão.";
        }
        final java.time.ZonedDateTime made = java.time.LocalDateTime.parse( currentBuild( ), java.time.format.DateTimeFormatter.ofPattern( "yyyyMMddHHmmss" ) )
                .atZone( java.time.ZoneOffset.UTC ).withZoneSameInstant( java.time.ZoneId.systemDefault( ) );
        return "A minha versão é de " + made.format( java.time.format.DateTimeFormatter.ofPattern( "dd/MM/yyyy 'às' HH:mm" ) ) + ". Eu me atualizo sozinho.";
    }

    static String payload( final String number, final String sha256 )
    {
        return "aizen-update\n" + number + "\n" + sha256;
    }

    /** Called with every answer of the server: installs the version if it is a newer one. */
    static void consider( final Version version, final ServerLink link, final NotifyConfig config )
    {
        if( version.number( ) == null || version.sha256( ) == null || version.signature( ) == null || !version.number( ).matches( "\\d{14}" )
            || currentBuild( ).equals( "0" ) || version.number( ).compareTo( currentBuild( ) ) <= 0
            || !config.getBoolean( "atualizar.sozinho", true ) || System.currentTimeMillis( ) - lastTry < 10 * 60_000L )
        {
            return;
        }
        // Not in the middle of something: the server says it again in some seconds
        if( RemoteHost.isBeingSeen( ) || LockService.isBusy( ) || installed( ) == null || !WORKING.compareAndSet( false, true ) )
        {
            return;
        }
        final Thread thread = new Thread( ( ) ->
        {
            try
            {
                final Path failed = config.getDir( ).resolve( "atualizacao-falhou" );
                if( Files.exists( failed ) && Files.readString( failed ).strip( ).equals( version.number( ) ) )
                {
                    lastTry = System.currentTimeMillis( );
                    return;
                }
                install( version, link, config.getDir( ) );
            }
            catch( final Exception e )
            {
                lastTry = System.currentTimeMillis( );
                log.log( Level.WARNING, "Could not update to " + version.number( ), e );
            }
            finally
            {
                WORKING.set( false );
            }
        }, "Shimeji update" );
        thread.setDaemon( true );
        thread.start( );
    }

    private static void install( final Version version, final ServerLink link, final Path settings ) throws Exception
    {
        if( !signed( version ) )
        {
            throw new GeneralSecurityException( "the signature of this version is not valid" );
        }
        log.log( Level.INFO, "Updating from {0} to {1}", new Object[ ] { currentBuild( ), version.number( ) } );
        final Path work = settings.resolve( "atualizacao" );
        delete( work );
        Files.createDirectories( work );
        final Path zip = work.resolve( "pacote.zip" );
        link.downloadVersion( zip );
        if( !sha256( zip ).equals( version.sha256( ) ) )
        {
            throw new GeneralSecurityException( "the downloaded file is not the one that was signed" );
        }
        final Path files = work.resolve( "novo" );
        unpack( zip, files );
        Files.delete( zip );
        if( !Files.isRegularFile( files.resolve( "Shimeji-ee.jar" ) ) || !Files.isRegularFile( files.resolve( "Shimeji-ee.exe" ) ) )
        {
            throw new IOException( "the package is not complete" );
        }

        final Path script = work.resolve( "atualizar.ps1" );
        try( InputStream in = Updater.class.getResourceAsStream( "atualizar.ps1" ) )
        {
            Files.copy( in, script, StandardCopyOption.REPLACE_EXISTING );
        }
        Files.writeString( settings.resolve( "atualizacao-nova" ), version.number( ) );
        if( RemoteHost.isBeingSeen( ) )
        {
            return; // somebody connected meanwhile: later
        }
        Assistant.say( "Vou me atualizar, já volto!", version.notes( ), "atualizar" );
        Thread.sleep( 5000 );
        new ProcessBuilder( "powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass",
                            "-File", script.toString( ), "-AizenPid", String.valueOf( ProcessHandle.current( ).pid( ) ),
                            "-From", files.toString( ), "-To", installed( ).toString( ), "-Settings", settings.toString( ), "-Build", version.number( ) )
                .directory( settings.toFile( ) ).redirectErrorStream( true ).redirectOutput( settings.resolve( "atualizacao.log" ).toFile( ) ).start( );
        SwingUtilities.invokeLater( ( ) -> Main.getInstance( ).exit( ) );
    }

    private static boolean signed( final Version version ) throws IOException, GeneralSecurityException
    {
        try( InputStream in = Updater.class.getResourceAsStream( "release-key.pub" ) )
        {
            if( in == null )
            {
                return false;
            }
            final byte[ ] encoded = Base64.getDecoder( ).decode( new String( in.readAllBytes( ), StandardCharsets.US_ASCII ).strip( ) );
            final PublicKey key = KeyFactory.getInstance( "Ed25519" ).generatePublic( new X509EncodedKeySpec( encoded ) );
            final Signature check = Signature.getInstance( "Ed25519" );
            check.initVerify( key );
            check.update( payload( version.number( ), version.sha256( ) ).getBytes( StandardCharsets.US_ASCII ) );
            return check.verify( Base64.getDecoder( ).decode( version.signature( ) ) );
        }
    }

    static String sha256( final Path file ) throws IOException, GeneralSecurityException
    {
        final MessageDigest digest = MessageDigest.getInstance( "SHA-256" );
        try( InputStream in = Files.newInputStream( file ) )
        {
            final byte[ ] buffer = new byte[ 1 << 16 ];
            for( int read; ( read = in.read( buffer ) ) > 0; )
            {
                digest.update( buffer, 0, read );
            }
        }
        return HexFormat.of( ).formatHex( digest.digest( ) );
    }

    /** Unpacks the files that are inside the folder "Shimeji-ee" of the zip. */
    private static void unpack( final Path zip, final Path to ) throws IOException
    {
        long total = 0;
        try( ZipInputStream in = new ZipInputStream( Files.newInputStream( zip ) ) )
        {
            for( ZipEntry entry; ( entry = in.getNextEntry( ) ) != null; )
            {
                final String name = entry.getName( ).replace( '\\', '/' );
                if( entry.isDirectory( ) || !name.startsWith( "Shimeji-ee/" ) )
                {
                    continue;
                }
                final Path file = to.resolve( name.substring( "Shimeji-ee/".length( ) ) ).normalize( );
                if( !file.startsWith( to ) )
                {
                    throw new IOException( "Bad name in the package: " + name );
                }
                Files.createDirectories( file.getParent( ) );
                total += Files.copy( in, file );
                if( total > MAX_UNPACKED )
                {
                    throw new IOException( "The package is too big" );
                }
            }
        }
    }

    private static void delete( final Path folder ) throws IOException
    {
        if( !Files.exists( folder ) )
        {
            return;
        }
        try( Stream<Path> all = Files.walk( folder ) )
        {
            for( final Path path : (Iterable<Path>)all.sorted( Comparator.reverseOrder( ) )::iterator )
            {
                Files.delete( path );
            }
        }
    }
}
