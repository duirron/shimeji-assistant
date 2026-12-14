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
        return config;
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
