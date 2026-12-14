package com.group_finity.mascot.assistant;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Keeps the server token encrypted with the user's password (PBKDF2 + AES-256-GCM), so
 * the settings file is useless to someone who copies it without knowing the password.
 * Stored as "v1:salt:iv:ciphertext" (Base64).
 */
final class TokenVault
{
    private static final int ITERATIONS = 210_000;
    private static final SecureRandom RANDOM = new SecureRandom( );

    private TokenVault( )
    {
    }

    static String lock( final String token, final String password ) throws GeneralSecurityException
    {
        final byte[] salt = new byte[ 16 ];
        final byte[] iv = new byte[ 12 ];
        RANDOM.nextBytes( salt );
        RANDOM.nextBytes( iv );
        final Cipher cipher = Cipher.getInstance( "AES/GCM/NoPadding" );
        cipher.init( Cipher.ENCRYPT_MODE, key( password, salt ), new GCMParameterSpec( 128, iv ) );
        final byte[] sealed = cipher.doFinal( token.getBytes( StandardCharsets.UTF_8 ) );
        final Base64.Encoder base64 = Base64.getEncoder( );
        return "v1:" + base64.encodeToString( salt ) + ":" + base64.encodeToString( iv ) + ":" + base64.encodeToString( sealed );
    }

    /** @return the token, or null if the password is wrong */
    static String unlock( final String locked, final String password ) throws GeneralSecurityException
    {
        final String[] parts = locked.split( ":" );
        if( parts.length != 4 || !parts[ 0 ].equals( "v1" ) )
        {
            throw new GeneralSecurityException( "Unknown format of servidor.token.cifrado" );
        }
        final Base64.Decoder base64 = Base64.getDecoder( );
        final Cipher cipher = Cipher.getInstance( "AES/GCM/NoPadding" );
        cipher.init( Cipher.DECRYPT_MODE, key( password, base64.decode( parts[ 1 ] ) ), new GCMParameterSpec( 128, base64.decode( parts[ 2 ] ) ) );
        try
        {
            return new String( cipher.doFinal( base64.decode( parts[ 3 ] ) ), StandardCharsets.UTF_8 );
        }
        catch( final AEADBadTagException e )
        {
            return null; // wrong password
        }
    }

    private static SecretKeySpec key( final String password, final byte[] salt ) throws GeneralSecurityException
    {
        final PBEKeySpec spec = new PBEKeySpec( password.toCharArray( ), salt, ITERATIONS, 256 );
        try
        {
            return new SecretKeySpec( SecretKeyFactory.getInstance( "PBKDF2WithHmacSHA256" ).generateSecret( spec ).getEncoded( ), "AES" );
        }
        finally
        {
            spec.clearPassword( );
        }
    }
}
