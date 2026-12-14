package com.group_finity.mascot.lock;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import com.group_finity.mascot.Main;

/**
 * Settings of the password lock, kept in conf/settings.properties. The password itself
 * is never stored: only a salted PBKDF2 hash of it.
 */
final class LockSettings
{
    static final int MIN_PASSWORD_LENGTH = 4;

    private static final String ENABLED = "LockEnabled";
    private static final String NAME = "LockName";
    private static final String PASSWORD = "LockPassword";
    private static final String IDLE_MINUTES = "LockIdleMinutes";
    private static final String HOLD_SECONDS = "LockHoldSeconds";

    private static final int ITERATIONS = 120_000;

    private LockSettings( )
    {
    }

    private static Properties properties( )
    {
        return Main.getInstance( ).getProperties( );
    }

    static boolean isEnabled( )
    {
        return Boolean.parseBoolean( properties( ).getProperty( ENABLED, "false" ) ) && hasPassword( );
    }

    static void setEnabled( final boolean enabled )
    {
        properties( ).setProperty( ENABLED, String.valueOf( enabled ) );
        Main.getInstance( ).saveSettings( );
    }

    static boolean hasPassword( )
    {
        return !properties( ).getProperty( PASSWORD, "" ).isEmpty( );
    }

    static String name( )
    {
        return properties( ).getProperty( NAME, "" ).trim( );
    }

    /** Minutes without mouse or keyboard before the password is asked (1 to 1440). */
    static int idleMinutes( )
    {
        return number( IDLE_MINUTES, 30, 1, 1440 );
    }

    /** Seconds the mouse cursor is held after a wrong password (5 to 600). */
    static int holdSeconds( )
    {
        return number( HOLD_SECONDS, 30, 5, 600 );
    }

    static void save( final String name, final String password, final int idleMinutes, final int holdSeconds )
    {
        final Properties p = properties( );
        p.setProperty( NAME, name.trim( ) );
        p.setProperty( PASSWORD, hash( password ) );
        p.setProperty( IDLE_MINUTES, String.valueOf( idleMinutes ) );
        p.setProperty( HOLD_SECONDS, String.valueOf( holdSeconds ) );
        p.setProperty( ENABLED, "true" );
        Main.getInstance( ).saveSettings( );
    }

    static boolean checkPassword( final String attempt )
    {
        final String[ ] parts = properties( ).getProperty( PASSWORD, "" ).split( "\\$" );
        if( parts.length != 4 || !"pbkdf2".equals( parts[ 0 ] ) )
        {
            return false;
        }
        try
        {
            final int iterations = Integer.parseInt( parts[ 1 ] );
            final byte[ ] salt = Base64.getDecoder( ).decode( parts[ 2 ] );
            final byte[ ] expected = Base64.getDecoder( ).decode( parts[ 3 ] );
            return MessageDigest.isEqual( expected, derive( attempt, salt, iterations ) );
        }
        catch( final IllegalArgumentException | GeneralSecurityException e )
        {
            return false;
        }
    }

    /** Parses a whole number in [min, max], or returns null. */
    static Integer parse( final String text, final int min, final int max )
    {
        try
        {
            final int value = Integer.parseInt( text.trim( ) );
            return value >= min && value <= max ? value : null;
        }
        catch( final NumberFormatException e )
        {
            return null;
        }
    }

    private static String hash( final String password )
    {
        try
        {
            final byte[ ] salt = new byte[ 16 ];
            new SecureRandom( ).nextBytes( salt );
            final Base64.Encoder base64 = Base64.getEncoder( );
            return "pbkdf2$" + ITERATIONS + "$" + base64.encodeToString( salt ) + "$" + base64.encodeToString( derive( password, salt, ITERATIONS ) );
        }
        catch( final GeneralSecurityException e )
        {
            throw new IllegalStateException( "PBKDF2 is not available", e );
        }
    }

    private static byte[ ] derive( final String password, final byte[ ] salt, final int iterations ) throws GeneralSecurityException
    {
        final PBEKeySpec spec = new PBEKeySpec( password.toCharArray( ), salt, iterations, 256 );
        try
        {
            return SecretKeyFactory.getInstance( "PBKDF2WithHmacSHA256" ).generateSecret( spec ).getEncoded( );
        }
        finally
        {
            spec.clearPassword( );
        }
    }

    private static int number( final String key, final int defaultValue, final int min, final int max )
    {
        final Integer value = parse( properties( ).getProperty( key, String.valueOf( defaultValue ) ), min, max );
        return value == null ? defaultValue : value;
    }
}
