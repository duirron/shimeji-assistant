package com.group_finity.mascot.assistant;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;

import com.google.gson.JsonParser;
import com.group_finity.mascot.notify.NotifyConfig;
import com.sun.jna.platform.win32.Crypt32Util;

/**
 * Sends a new version to your server, signed, for all the Aizens to install. Used by
 * publicar.cmd, only on the computer where the versions are made:
 *
 * <pre>
 * java -cp Shimeji-ee.jar ...Publisher chave FILE...       makes the key pair; writes the public key to the files
 * java -cp Shimeji-ee.jar ...Publisher publicar ZIP NOTES  signs and sends
 * </pre>
 *
 * The private key stays in the user's folder, protected by Windows (only this account on
 * this computer can read it), and never goes to the repository or the server.
 */
public final class Publisher
{
    private Publisher( )
    {
    }

    public static void main( final String[ ] args ) throws Exception
    {
        final NotifyConfig config = NotifyConfig.load( );
        final Path keyFile = config.getDir( ).resolve( "publicar.chave" );
        if( args.length >= 2 && args[ 0 ].equals( "chave" ) )
        {
            if( Files.exists( keyFile ) )
            {
                fail( "Já existe uma chave em " + keyFile + ". Trocar a chave obriga a reinstalar todos os Aizens na mão." );
            }
            final KeyPair pair = KeyPairGenerator.getInstance( "Ed25519" ).generateKeyPair( );
            Files.write( keyFile, Crypt32Util.cryptProtectData( pair.getPrivate( ).getEncoded( ) ) );
            for( int i = 1; i < args.length; i++ )
            {
                Files.writeString( Path.of( args[ i ] ), Base64.getEncoder( ).encodeToString( pair.getPublic( ).getEncoded( ) ) + "\n" );
            }
            System.out.println( "Chave criada em " + keyFile );
            return;
        }
        if( args.length < 2 || !args[ 0 ].equals( "publicar" ) )
        {
            fail( "Uso: publicar ZIP [NOTAS]" );
        }
        if( !Files.exists( keyFile ) )
        {
            fail( "Este computador não tem a chave para publicar (" + keyFile + ")." );
        }
        final String url = config.get( "servidor.url", "" ).replaceAll( "/+$", "" );
        if( url.isEmpty( ) )
        {
            fail( "Falta o endereço do servidor: conecte o Aizen deste computador primeiro." );
        }
        final Path zip = Path.of( args[ 1 ] );
        final String number = Updater.currentBuild( );
        final String sha256 = Updater.sha256( zip );
        final PrivateKey key = KeyFactory.getInstance( "Ed25519" )
                                         .generatePrivate( new PKCS8EncodedKeySpec( Crypt32Util.cryptUnprotectData( Files.readAllBytes( keyFile ) ) ) );
        final Signature signature = Signature.getInstance( "Ed25519" );
        signature.initSign( key );
        signature.update( Updater.payload( number, sha256 ).getBytes( StandardCharsets.US_ASCII ) );
        System.out.println( "Enviando a versão " + number + " para " + url + "..." );
        final HttpResponse<String> response = HttpClient.newBuilder( ).version( HttpClient.Version.HTTP_1_1 ).build( ).send(
                HttpRequest.newBuilder( URI.create( url + "/versao" ) ).timeout( Duration.ofMinutes( 20 ) )
                           .header( "Content-Type", "application/zip" ).header( "X-Versao", number ).header( "X-Sha256", sha256 )
                           .header( "X-Assinatura", Base64.getEncoder( ).encodeToString( signature.sign( ) ) )
                           .header( "X-Notas", URLEncoder.encode( args.length > 2 ? args[ 2 ] : "", StandardCharsets.UTF_8 ).replace( "+", "%20" ) )
                           .POST( HttpRequest.BodyPublishers.ofFile( zip ) ).build( ), HttpResponse.BodyHandlers.ofString( ) );
        if( response.statusCode( ) == 404 )
        {
            fail( "O servidor ainda não tem a central de atualização: suba o hub novo no Coolify." );
        }
        String reply = "HTTP " + response.statusCode( );
        try
        {
            reply = JsonParser.parseString( response.body( ) ).getAsJsonObject( ).get( "resposta" ).getAsString( );
        }
        catch( final RuntimeException e )
        {
            // not from the hub: the status says enough
        }
        if( response.statusCode( ) != 200 )
        {
            fail( reply );
        }
        System.out.println( reply + " Os Aizens ligados se atualizam em menos de um minuto." );
    }

    private static void fail( final String message )
    {
        System.err.println( message );
        System.exit( 1 );
    }
}
