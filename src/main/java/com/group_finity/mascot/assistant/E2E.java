package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.XECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.NamedParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.XECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * End-to-end encryption between the Aizens: the server (and Cloudflare, or anybody else who opens the
 * HTTPS on the way) only passes along what it cannot read.
 * <p>
 * Each Aizen has its own identity, an X25519 key pair made on its first start; the private half never
 * leaves the computer (kept by Windows, DPAPI). The server hands out the public halves; each Aizen
 * keeps the first one it sees of every computer and never swaps it by itself (a different one later
 * is asked to the user: it may be a reinstall, or somebody in the middle).
 * <p>
 * Something for another Aizen is sealed with a key that comes from two X25519 agreements, a fresh one
 * and the one between the two identities: only that Aizen opens it, and it knows who sealed it.
 * AES-256-GCM, keys by HKDF-SHA256.
 */
final class E2E
{
    /** Where the identity and the known keys of the others are kept. */
    interface Store
    {
        String get( String key );

        void set( String key, String value );

        /** Kept by the operating system (DPAPI): only this account on this computer reads it. */
        byte[ ] protect( byte[ ] data );

        byte[ ] unprotect( byte[ ] data );
    }

    static final String SEALED = "e2e1.";
    private static final SecureRandom RANDOM = new SecureRandom( );
    private static final Base64.Encoder B64 = Base64.getUrlEncoder( ).withoutPadding( );
    private static final Base64.Decoder UNB64 = Base64.getUrlDecoder( );

    private final Store store;
    private final PrivateKey secret;
    private final byte[ ] publicKey;

    E2E( final Store store ) throws GeneralSecurityException
    {
        this.store = store;
        final String kept = store.get( "servidor.identidade" );
        KeyPair pair = null;
        if( kept != null && !kept.isEmpty( ) )
        {
            try
            {
                final byte[ ] encoded = store.unprotect( Base64.getDecoder( ).decode( kept ) );
                final PrivateKey loaded = KeyFactory.getInstance( "X25519" ).generatePrivate( new PKCS8EncodedKeySpec( encoded ) );
                pair = new KeyPair( publicOf( loaded ), loaded );
            }
            catch( final RuntimeException | GeneralSecurityException e )
            {
                pair = null; // another computer or Windows account: a new identity
            }
        }
        if( pair == null )
        {
            pair = KeyPairGenerator.getInstance( "X25519" ).generateKeyPair( );
            store.set( "servidor.identidade", Base64.getEncoder( ).encodeToString( store.protect( pair.getPrivate( ).getEncoded( ) ) ) );
        }
        secret = pair.getPrivate( );
        publicKey = raw( ( XECPublicKey ) pair.getPublic( ) );
    }

    /** The public half of an X25519 private key: the agreement with the base point 9. */
    private static PublicKey publicOf( final PrivateKey key ) throws GeneralSecurityException
    {
        final byte[ ] nine = new byte[ 32 ];
        nine[ 0 ] = 9;
        return xPublic( x25519( key, nine ) );
    }

    /** This computer's public key, as the server passes it. */
    String publicKey( )
    {
        return B64.encodeToString( publicKey );
    }

    /** What a person compares to know a key: "3f2a 91c0 ..." */
    static String fingerprint( final String key )
    {
        try
        {
            final byte[ ] hash = MessageDigest.getInstance( "SHA-256" ).digest( UNB64.decode( key ) );
            return HexFormat.of( ).formatHex( hash, 0, 8 ).replaceAll( "(.{4})(?!$)", "$1 " );
        }
        catch( final GeneralSecurityException | IllegalArgumentException e )
        {
            return "?";
        }
    }

    String fingerprint( )
    {
        return fingerprint( publicKey( ) );
    }

    // ---------------------------------------------------------------- the keys of the others

    /** The key kept for this computer, or null. */
    String known( final String computer )
    {
        final String key = store.get( "computador." + computer + ".chave" );
        return key == null || key.isEmpty( ) ? null : key;
    }

    void trust( final String computer, final String key )
    {
        store.set( "computador." + computer + ".chave", key );
    }

    static boolean isKey( final String key )
    {
        try
        {
            return key != null && UNB64.decode( key ).length == 32;
        }
        catch( final IllegalArgumentException e )
        {
            return false;
        }
    }

    // ---------------------------------------------------------------- sealed messages

    /** Only this computer opens it. @param label what it is ("pedido", "resposta"...): one is not taken for another */
    String seal( final String computer, final String text, final String label ) throws GeneralSecurityException
    {
        return SEALED + B64.encodeToString( seal( computer, text.getBytes( StandardCharsets.UTF_8 ), label ) );
    }

    String open( final String computer, final String sealed, final String label ) throws GeneralSecurityException
    {
        if( !sealed.startsWith( SEALED ) )
        {
            throw new GeneralSecurityException( "Not sealed" );
        }
        try
        {
            return new String( open( computer, UNB64.decode( sealed.substring( SEALED.length( ) ) ), label ), StandardCharsets.UTF_8 );
        }
        catch( final IllegalArgumentException e )
        {
            throw new GeneralSecurityException( "Bad sealed text", e );
        }
    }

    /** fresh public key (32) + iv (12) + AES-GCM of the text */
    byte[ ] seal( final String computer, final byte[ ] data, final String label ) throws GeneralSecurityException
    {
        final byte[ ] them = keyOf( computer );
        final KeyPair fresh = KeyPairGenerator.getInstance( "X25519" ).generateKeyPair( );
        final byte[ ] freshPublic = raw( ( XECPublicKey ) fresh.getPublic( ) );
        final byte[ ] key = hkdf( concat( x25519( fresh.getPrivate( ), them ), x25519( secret, them ) ),
                                  concat( freshPublic, publicKey, them ), "aizen e2e " + label, 32 );
        final byte[ ] iv = new byte[ 12 ];
        RANDOM.nextBytes( iv );
        return concat( freshPublic, iv, gcm( Cipher.ENCRYPT_MODE, key, iv, data, label ) );
    }

    byte[ ] open( final String computer, final byte[ ] sealed, final String label ) throws GeneralSecurityException
    {
        if( sealed.length < 32 + 12 + 16 )
        {
            throw new GeneralSecurityException( "Too short" );
        }
        final byte[ ] them = keyOf( computer );
        final byte[ ] freshPublic = Arrays.copyOfRange( sealed, 0, 32 );
        final byte[ ] key = hkdf( concat( x25519( secret, freshPublic ), x25519( secret, them ) ),
                                  concat( freshPublic, them, publicKey ), "aizen e2e " + label, 32 );
        return gcm( Cipher.DECRYPT_MODE, key, Arrays.copyOfRange( sealed, 32, 44 ), Arrays.copyOfRange( sealed, 44, sealed.length ), label );
    }

    private byte[ ] keyOf( final String computer ) throws GeneralSecurityException
    {
        final String key = known( computer );
        if( key == null )
        {
            throw new GeneralSecurityException( "No key of " + computer );
        }
        return UNB64.decode( key );
    }

    /** The agreement between the two identities alone: binds a remote session to both computers. */
    byte[ ] between( final String computer ) throws GeneralSecurityException
    {
        return x25519( secret, keyOf( computer ) );
    }

    // ---------------------------------------------------------------- big files

    /** Plain bytes in each record of an encrypted file: each has its own tag, the last one says it is the last. */
    private static final int RECORD = 1024 * 1024;

    /** The size of the encrypted file. */
    static long sealedSize( final long size )
    {
        final long records = Math.max( 1, ( size + RECORD - 1 ) / RECORD );
        return size + records * 16;
    }

    /** Encrypts a file with a key of its own (AES-256-GCM in records of 1 MB). */
    static void sealFile( final Path from, final Path to, final byte[ ] key ) throws IOException, GeneralSecurityException
    {
        final long size = Files.size( from );
        try( InputStream in = Files.newInputStream( from ); OutputStream out = Files.newOutputStream( to ) )
        {
            final byte[ ] buffer = new byte[ RECORD ];
            long done = 0;
            long number = 0;
            do
            {
                final int length = in.readNBytes( buffer, 0, ( int ) Math.min( RECORD, size - done ) );
                done += length;
                final boolean last = done >= size;
                out.write( gcm( Cipher.ENCRYPT_MODE, key, recordIv( number++, last ), Arrays.copyOf( buffer, length ), "arquivo" ) );
            }
            while( done < size );
        }
    }

    static void openFile( final Path from, final Path to, final byte[ ] key ) throws IOException, GeneralSecurityException
    {
        final long size = Files.size( from );
        try( InputStream in = Files.newInputStream( from ); OutputStream out = Files.newOutputStream( to ) )
        {
            final byte[ ] buffer = new byte[ RECORD + 16 ];
            long done = 0;
            long number = 0;
            do
            {
                final int length = in.readNBytes( buffer, 0, ( int ) Math.min( RECORD + 16, size - done ) );
                if( length < 16 )
                {
                    throw new GeneralSecurityException( "Cut file" );
                }
                done += length;
                // A record that is not the last one with the "last" mark (or the other way round) does not open
                out.write( gcm( Cipher.DECRYPT_MODE, key, recordIv( number++, done >= size ), Arrays.copyOf( buffer, length ), "arquivo" ) );
            }
            while( done < size );
        }
    }

    private static byte[ ] recordIv( final long number, final boolean last )
    {
        return ByteBuffer.allocate( 12 ).putInt( last ? 1 : 0 ).putLong( number ).array( );
    }

    static byte[ ] newKey( )
    {
        final byte[ ] key = new byte[ 32 ];
        RANDOM.nextBytes( key );
        return key;
    }

    // ---------------------------------------------------------------- remote screen

    /**
     * The encryption of one remote screen session. Both sides make a P-256 key pair for this session
     * only (the browser of the panel knows P-256); when both are Aizens, the agreement of their
     * identities goes into the key too, so nobody in the middle can stand for either.
     */
    static final class Session
    {
        private final KeyPair mine = pair( );
        private byte[ ] sendKey;
        private byte[ ] receiveKey;
        private long sent;
        private long received;

        private static KeyPair pair( )
        {
            try
            {
                final KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
                generator.initialize( new ECGenParameterSpec( "secp256r1" ) );
                return generator.generateKeyPair( );
            }
            catch( final GeneralSecurityException e )
            {
                throw new IllegalStateException( e );
            }
        }

        /** This side's public key for the session: 65 bytes, uncompressed, as browsers write it. */
        String publicKey( )
        {
            final ECPoint point = ( ( ECPublicKey ) mine.getPublic( ) ).getW( );
            return Base64.getEncoder( ).encodeToString( concat( new byte[ ] { 4 }, fixed( point.getAffineX( ) ), fixed( point.getAffineY( ) ) ) );
        }

        /**
         * @param host whether this side is the computer being seen
         * @param both the agreement of the two identities, or null (the browser of the panel)
         */
        void agree( final String theirs, final boolean host, final byte[ ] both ) throws GeneralSecurityException
        {
            final byte[ ] other = Base64.getDecoder( ).decode( theirs );
            if( other.length != 65 || other[ 0 ] != 4 )
            {
                throw new GeneralSecurityException( "Bad session key" );
            }
            final ECParameterSpec curve = ( ( ECPublicKey ) mine.getPublic( ) ).getParams( );
            final PublicKey them = KeyFactory.getInstance( "EC" ).generatePublic( new ECPublicKeySpec(
                    new ECPoint( new BigInteger( 1, Arrays.copyOfRange( other, 1, 33 ) ), new BigInteger( 1, Arrays.copyOfRange( other, 33, 65 ) ) ), curve ) );
            final KeyAgreement agreement = KeyAgreement.getInstance( "ECDH" );
            agreement.init( mine.getPrivate( ) );
            agreement.doPhase( them, true );
            final byte[ ] mineRaw = Base64.getDecoder( ).decode( publicKey( ) );
            final byte[ ] hostKey = host ? mineRaw : other;
            final byte[ ] viewerKey = host ? other : mineRaw;
            final byte[ ] secret = both == null ? agreement.generateSecret( ) : concat( agreement.generateSecret( ), both );
            final byte[ ] salt = MessageDigest.getInstance( "SHA-256" ).digest( concat( "aizen tela v1".getBytes( StandardCharsets.UTF_8 ), hostKey, viewerKey ) );
            final byte[ ] toViewer = hkdf( secret, salt, "host para quem ve", 32 );
            final byte[ ] toHost = hkdf( secret, salt, "quem ve para host", 32 );
            synchronized( this )
            {
                sendKey = host ? toViewer : toHost;
                receiveKey = host ? toHost : toViewer;
                sent = 0;
                received = 0;
            }
        }

        synchronized boolean ready( )
        {
            return sendKey != null;
        }

        /** One message: its kind (0 text, 1 picture) and its bytes, encrypted with the next number. */
        synchronized byte[ ] seal( final int kind, final byte[ ] data ) throws GeneralSecurityException
        {
            final byte[ ] plain = new byte[ data.length + 1 ];
            plain[ 0 ] = ( byte ) kind;
            System.arraycopy( data, 0, plain, 1, data.length );
            return gcm( Cipher.ENCRYPT_MODE, sendKey, counter( sent++ ), plain, null );
        }

        /** @return the kind in the first byte, then the bytes; a message out of order or changed does not open */
        synchronized byte[ ] open( final byte[ ] sealed ) throws GeneralSecurityException
        {
            if( receiveKey == null )
            {
                throw new GeneralSecurityException( "No session key yet" );
            }
            return gcm( Cipher.DECRYPT_MODE, receiveKey, counter( received++ ), sealed, null );
        }

        private static byte[ ] counter( final long number )
        {
            return ByteBuffer.allocate( 12 ).putInt( 0 ).putLong( number ).array( );
        }

        private static byte[ ] fixed( final BigInteger value )
        {
            final byte[ ] bytes = value.toByteArray( );
            final byte[ ] out = new byte[ 32 ];
            final int length = Math.min( 32, bytes.length );
            System.arraycopy( bytes, bytes.length - length, out, 32 - length, length );
            return out;
        }
    }

    // ---------------------------------------------------------------- pieces

    private static byte[ ] gcm( final int mode, final byte[ ] key, final byte[ ] iv, final byte[ ] data, final String label ) throws GeneralSecurityException
    {
        final Cipher cipher = Cipher.getInstance( "AES/GCM/NoPadding" );
        cipher.init( mode, new SecretKeySpec( key, "AES" ), new GCMParameterSpec( 128, iv ) );
        if( label != null )
        {
            cipher.updateAAD( label.getBytes( StandardCharsets.UTF_8 ) );
        }
        return cipher.doFinal( data );
    }

    private static byte[ ] x25519( final PrivateKey mine, final byte[ ] theirs ) throws GeneralSecurityException
    {
        final KeyAgreement agreement = KeyAgreement.getInstance( "X25519" );
        agreement.init( mine );
        agreement.doPhase( xPublic( theirs ), true );
        final byte[ ] secret = agreement.generateSecret( );
        if( Arrays.equals( secret, new byte[ 32 ] ) )
        {
            throw new GeneralSecurityException( "Weak key" );
        }
        return secret;
    }

    private static PublicKey xPublic( final byte[ ] raw ) throws GeneralSecurityException
    {
        final byte[ ] reversed = new byte[ 32 ];
        for( int i = 0; i < 32; i++ )
        {
            reversed[ i ] = raw[ 31 - i ];
        }
        reversed[ 0 ] &= 0x7f;
        return KeyFactory.getInstance( "X25519" ).generatePublic( new XECPublicKeySpec( NamedParameterSpec.X25519, new BigInteger( 1, reversed ) ) );
    }

    /** The 32 bytes of an X25519 public key, little-endian (as everybody writes it). */
    private static byte[ ] raw( final XECPublicKey key )
    {
        final byte[ ] big = key.getU( ).toByteArray( );
        final byte[ ] out = new byte[ 32 ];
        for( int i = 0; i < Math.min( 32, big.length ); i++ )
        {
            out[ i ] = big[ big.length - 1 - i ];
        }
        return out;
    }

    /** HKDF-SHA256 (RFC 5869). */
    static byte[ ] hkdf( final byte[ ] secret, final byte[ ] salt, final String info, final int length ) throws GeneralSecurityException
    {
        final Mac mac = Mac.getInstance( "HmacSHA256" );
        mac.init( new SecretKeySpec( salt.length == 0 ? new byte[ 32 ] : salt, "HmacSHA256" ) );
        final byte[ ] prk = mac.doFinal( secret );
        mac.init( new SecretKeySpec( prk, "HmacSHA256" ) );
        final byte[ ] out = new byte[ length ];
        byte[ ] block = new byte[ 0 ];
        for( int done = 0, i = 1; done < length; i++ )
        {
            mac.update( block );
            mac.update( info.getBytes( StandardCharsets.UTF_8 ) );
            mac.update( ( byte ) i );
            block = mac.doFinal( );
            System.arraycopy( block, 0, out, done, Math.min( block.length, length - done ) );
            done += block.length;
        }
        return out;
    }

    static byte[ ] concat( final byte[ ]... parts )
    {
        int length = 0;
        for( final byte[ ] part : parts )
        {
            length += part.length;
        }
        final byte[ ] out = new byte[ length ];
        int at = 0;
        for( final byte[ ] part : parts )
        {
            System.arraycopy( part, 0, out, at, part.length );
            at += part.length;
        }
        return out;
    }
}
