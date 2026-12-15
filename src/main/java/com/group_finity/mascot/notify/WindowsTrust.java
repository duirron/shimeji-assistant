package com.group_finity.mascot.notify;

import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.stream.Stream;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Secure connections that accept the certificates Java trusts and also the ones Windows does.
 * Antivirus programs that check e-mail (Kaspersky, Avast...) show their own certificate, known
 * only to Windows. Anything that neither trusts is still refused.
 */
final class WindowsTrust implements X509TrustManager
{
    private final X509TrustManager java;
    private final X509TrustManager windows;

    private WindowsTrust( ) throws GeneralSecurityException, java.io.IOException
    {
        java = manager( null );
        final KeyStore store = KeyStore.getInstance( "Windows-ROOT" );
        store.load( null, null );
        windows = manager( store );
    }

    static SSLSocketFactory sockets( ) throws GeneralSecurityException, java.io.IOException
    {
        final SSLContext context = SSLContext.getInstance( "TLS" );
        context.init( null, new TrustManager[ ] { new WindowsTrust( ) }, null );
        return context.getSocketFactory( );
    }

    private static X509TrustManager manager( final KeyStore store ) throws GeneralSecurityException
    {
        final TrustManagerFactory factory = TrustManagerFactory.getInstance( TrustManagerFactory.getDefaultAlgorithm( ) );
        factory.init( store );
        for( final TrustManager manager : factory.getTrustManagers( ) )
        {
            if( manager instanceof final X509TrustManager x509 )
            {
                return x509;
            }
        }
        throw new GeneralSecurityException( "No X.509 trust manager" );
    }

    @Override
    public void checkServerTrusted( final X509Certificate[ ] chain, final String type ) throws CertificateException
    {
        try
        {
            java.checkServerTrusted( chain, type );
        }
        catch( final CertificateException e )
        {
            windows.checkServerTrusted( chain, type );
        }
    }

    @Override
    public void checkClientTrusted( final X509Certificate[ ] chain, final String type ) throws CertificateException
    {
        throw new CertificateException( "Only for connecting to servers" );
    }

    @Override
    public X509Certificate[ ] getAcceptedIssuers( )
    {
        return Stream.of( java.getAcceptedIssuers( ), windows.getAcceptedIssuers( ) ).flatMap( Stream::of ).toArray( X509Certificate[ ]::new );
    }
}
