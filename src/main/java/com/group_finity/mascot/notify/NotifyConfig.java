package com.group_finity.mascot.notify;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;

/**
 * Settings of the notification feature. They live in the user's profile
 * (~/.shimeji-notify), not in the Shimeji folder, because they hold passwords
 * and the API token.
 */
public final class NotifyConfig
{
    private final Path dir;
    private final Properties properties = new Properties( );
    private final String token;

    private NotifyConfig( final Path dir, final String token )
    {
        this.dir = dir;
        this.token = token;
    }

    public static NotifyConfig load( ) throws IOException
    {
        final Path dir = Paths.get( System.getProperty( "user.home" ), ".shimeji-notify" );
        Files.createDirectories( dir );

        final Path file = dir.resolve( "notify.properties" );
        if( !Files.exists( file ) )
        {
            try( InputStream in = NotifyConfig.class.getResourceAsStream( "notify.properties.template" ) )
            {
                Files.copy( in, file );
            }
        }
        else
        {
            addNewSections( file );
        }

        final Path tokenFile = dir.resolve( "token" );
        if( !Files.exists( tokenFile ) )
        {
            final byte[] bytes = new byte[ 32 ];
            new SecureRandom( ).nextBytes( bytes );
            Files.writeString( tokenFile, HexFormat.of( ).formatHex( bytes ), StandardCharsets.US_ASCII );
        }

        final NotifyConfig config = new NotifyConfig( dir, Files.readString( tokenFile, StandardCharsets.US_ASCII ).strip( ) );
        try( Reader reader = Files.newBufferedReader( file, StandardCharsets.UTF_8 ) )
        {
            config.properties.load( reader );
        }
        config.importServer( );
        return config;
    }

    /**
     * An installer made by "build.cmd instalador" carries conf/servidor.properties with the
     * server's address (never the token): it is taken the first time, so connecting needs
     * only the name of the computer and the server's password.
     */
    private void importServer( ) throws IOException
    {
        final Path bundled = Paths.get( "conf", "servidor.properties" );
        if( !get( "servidor.url", "" ).isEmpty( ) || !Files.isRegularFile( bundled ) )
        {
            return;
        }
        final Properties server = new Properties( );
        try( Reader reader = Files.newBufferedReader( bundled, StandardCharsets.UTF_8 ) )
        {
            server.load( reader );
        }
        for( final String key : List.of( "servidor.url" ) )
        {
            final String value = server.getProperty( key, "" ).strip( );
            if( !value.isEmpty( ) )
            {
                set( key, value );
            }
        }
    }

    /** Changes one setting and saves it in notify.properties (the comments are kept). */
    public synchronized void set( final String key, final String value ) throws IOException
    {
        final Path file = dir.resolve( "notify.properties" );
        final List<String> lines = new ArrayList<>( Files.readAllLines( file, StandardCharsets.UTF_8 ) );
        final String escaped = value.replace( "\\", "\\\\" );
        boolean found = false;
        for( int i = 0; i < lines.size( ); i++ )
        {
            if( lines.get( i ).matches( "\\s*" + java.util.regex.Pattern.quote( key ) + "\\s*[=:].*" ) )
            {
                lines.set( i, key + "=" + escaped );
                found = true;
            }
        }
        if( !found )
        {
            lines.add( key + "=" + escaped );
        }
        Files.write( file, lines, StandardCharsets.UTF_8 );
        properties.setProperty( key, value );
    }

    /** Settings files made by older versions get the sections added since, with their defaults. */
    private static void addNewSections( final Path file ) throws IOException
    {
        final String current = Files.readString( file, StandardCharsets.UTF_8 );
        final String template;
        try( InputStream in = NotifyConfig.class.getResourceAsStream( "notify.properties.template" ) )
        {
            template = new String( in.readAllBytes( ), StandardCharsets.UTF_8 ).replace( "\r\n", "\n" );
        }
        // Sections start with "# --- Title ---": add each one whose title is not in the file yet
        final StringBuilder missing = new StringBuilder( );
        for( final String section : template.split( "\n(?=# --- )" ) )
        {
            if( !section.startsWith( "# --- " ) )
            {
                continue;
            }
            final String title = section.substring( 0, section.indexOf( '\n' ) < 0 ? section.length( ) : section.indexOf( '\n' ) )
                                        .replaceAll( "-+\\s*$", "" ).strip( );
            if( !current.contains( title ) )
            {
                missing.append( System.lineSeparator( ) );
                for( final String line : section.strip( ).split( "\n" ) )
                {
                    // A setting already in the file keeps its value: never add a second one after it
                    final int equals = line.indexOf( '=' );
                    final String key = equals > 0 && !line.startsWith( "#" ) ? line.substring( 0, equals ).strip( ) : null;
                    if( key != null && java.util.regex.Pattern.compile( "(?m)^\\s*" + java.util.regex.Pattern.quote( key ) + "\\s*[=:]" ).matcher( current ).find( ) )
                    {
                        continue;
                    }
                    missing.append( line ).append( System.lineSeparator( ) );
                }
            }
        }
        if( missing.length( ) > 0 )
        {
            Files.writeString( file, current + missing, StandardCharsets.UTF_8 );
        }
    }

    public Path getDir( )
    {
        return dir;
    }

    public String getToken( )
    {
        return token;
    }

    public String get( final String key, final String defaultValue )
    {
        final String value = properties.getProperty( key );
        return value == null || value.isBlank( ) ? defaultValue : value.strip( );
    }

    public int getInt( final String key, final int defaultValue )
    {
        try
        {
            return Integer.parseInt( get( key, String.valueOf( defaultValue ) ) );
        }
        catch( final NumberFormatException e )
        {
            return defaultValue;
        }
    }

    public boolean getBoolean( final String key, final boolean defaultValue )
    {
        return Boolean.parseBoolean( get( key, String.valueOf( defaultValue ) ) );
    }

    /** All keys that start with the prefix, sorted. */
    public List<String> keysStartingWith( final String prefix )
    {
        final List<String> keys = new ArrayList<>( );
        for( final String key : properties.stringPropertyNames( ) )
        {
            if( key.startsWith( prefix ) )
            {
                keys.add( key );
            }
        }
        java.util.Collections.sort( keys );
        return keys;
    }

    /** Comma separated list. */
    public List<String> getList( final String key )
    {
        final List<String> list = new ArrayList<>( );
        for( final String part : get( key, "" ).split( "," ) )
        {
            if( !part.isBlank( ) )
            {
                list.add( part.strip( ) );
            }
        }
        return list;
    }
}
