package com.group_finity.mascot.assistant;

import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.imageio.ImageIO;
import javax.swing.Timer;

import com.group_finity.mascot.assistant.Assistant.Reply;
import com.group_finity.mascot.notify.NotifyConfig;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.POINT;

/**
 * What the Aizen does between the computers when asked, by voice or typing: shows the other one's
 * screen, sends files, the last download or a picture of this screen, to it or to the phone.
 * Without saying to whom, it asks, with a button for each place.
 */
final class Sharing
{
    private static final Logger log = Logger.getLogger( Sharing.class.getName( ) );

    private static final String SEND = "^(?:me )?(?:manda|mande|mandar|envia|envie|enviar|passa|passe|passar) ";
    private static final Pattern SEE = Pattern.compile( "^(?:me )?(?:mostra|mostre|mostrar|abre|abra|abrir|acessa|acesse|acessar|controla|controlar|ve|ver|quero ver|quero acessar)"
                                                        + " (?:a )?(?:outra )?(?:tela|area de trabalho)$" );
    /** Only with the computer said: "acessa o trabalho", "entra no computador da ana". */
    private static final Pattern ACCESS = Pattern.compile( "^(?:acessa|acesse|acessar|controla|controlar|entra|entrar)(?: (?:o|no) computador)?$" );
    private static final Pattern FILE = Pattern.compile( SEND + "(?:(?:um|uns|o|os|meu|meus) )?(?:arquivo|arquivos|documento|documentos)$" );
    private static final Pattern LAST = Pattern.compile( SEND + "(?:(?:o|a|meu|minha) )?(?:ultimo|ultima) (?:arquivo|download|documento)(?: baixado| que (?:eu )?baixei)?$" );
    private static final Pattern PRINT = Pattern.compile( SEND + "(?:(?:um|uma|o|a) )?(?:print|captura|foto)(?: (?:da|de|desta|dessa)(?: minha)? tela)?$" );
    private static final Pattern PHONE = Pattern.compile( "^(.+) (?:no|pro|pra|ao|para|para o|pelo)(?: meu)? (?:celular|telefone|painel)$" );

    private static final String PHONE_LABEL = "Celular (painel)";

    private final NotifyConfig config;
    private final Assistant assistant;

    Sharing( final NotifyConfig config, final Assistant assistant )
    {
        this.config = config;
        this.assistant = assistant;
    }

    // ---------------------------------------------------------------- understanding

    /** @return the answer, or null when the request is about something else */
    Reply request( final String request, final List<RemotePeer> peers )
    {
        String to = null;
        String what = request;
        final Matcher phone = PHONE.matcher( request );
        if( phone.matches( ) )
        {
            to = FileTransfer.PANEL;
            what = phone.group( 1 );
        }
        search:
        for( final RemotePeer peer : peers )
        {
            for( final String form : peer.spoken( ) )
            {
                final String spoken = " " + Assistant.normalize( form );
                if( to == null && request.endsWith( spoken ) )
                {
                    to = peer.name( );
                    what = request.substring( 0, request.length( ) - spoken.length( ) ).strip( );
                    break search;
                }
            }
        }

        final boolean computer = to != null && !to.equals( FileTransfer.PANEL );
        if( SEE.matcher( what ).matches( ) || ( computer && ACCESS.matcher( what ).matches( ) ) )
        {
            return computer ? see( to ) : to != null ? null : whichComputer( peers );
        }
        if( FILE.matcher( what ).matches( ) )
        {
            return withPlace( to, peers, "Mando para quem?", this::chooseFiles );
        }
        if( LAST.matcher( what ).matches( ) )
        {
            return lastDownload( to, peers );
        }
        if( PRINT.matcher( what ).matches( ) )
        {
            return withPlace( to, peers, "Mando o print para quem?", this::sendPrint );
        }
        return null;
    }

    /** What can be said, for the voice. */
    Set<String> spokenPhrases( final List<RemotePeer> peers )
    {
        final Set<String> phrases = new LinkedHashSet<>( );
        final List<String> things = List.of( "manda um arquivo", "manda o último arquivo", "manda um print", "manda um print da tela" );
        phrases.addAll( things );
        phrases.addAll( List.of( "mostra a tela", "abre a tela", "mostra a área de trabalho" ) );
        for( final String thing : things )
        {
            phrases.add( thing + " pro celular" );
            phrases.add( thing + " pro painel" );
        }
        for( final RemotePeer peer : peers )
        {
            for( final String spoken : peer.spoken( ) )
            {
                for( final String thing : things )
                {
                    phrases.add( thing + " " + spoken );
                }
                for( final String see : List.of( "mostra a tela", "abre a tela", "acessa a tela", "mostra a área de trabalho", "acessa", "acessa o computador" ) )
                {
                    phrases.add( see + " " + spoken );
                }
            }
        }
        return phrases;
    }

    // ---------------------------------------------------------------- the other screen

    private static Reply see( final String computer )
    {
        Assistant.openRemoteScreen( computer );
        return Reply.of( "Abrindo a tela de " + computer + "...", "luneta" );
    }

    private static Reply whichComputer( final List<RemotePeer> peers )
    {
        if( peers.isEmpty( ) )
        {
            return Reply.of( "Nenhum outro computador está conectado agora." );
        }
        if( peers.size( ) == 1 )
        {
            return see( peers.get( 0 ).name( ) );
        }
        final List<String> names = peers.stream( ).map( RemotePeer::name ).limit( 5 ).toList( );
        return Reply.choose( "Qual computador?", names, i -> see( names.get( i ) ) );
    }

    // ---------------------------------------------------------------- files

    private interface Delivery
    {
        Reply to( String place );
    }

    /** Asks where to, when it was not said. */
    private static Reply withPlace( final String to, final List<RemotePeer> peers, final String question, final Delivery delivery )
    {
        if( !Assistant.hasServer( ) )
        {
            return Reply.of( "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor." );
        }
        if( to != null )
        {
            return delivery.to( to );
        }
        final List<String> places = new ArrayList<>( peers.stream( ).map( RemotePeer::name ).limit( 4 ).toList( ) );
        final List<String> labels = new ArrayList<>( places );
        places.add( FileTransfer.PANEL );
        labels.add( PHONE_LABEL );
        labels.add( "Cancelar" );
        return Reply.choose( question, labels, i -> i < places.size( ) ? delivery.to( places.get( i ) ) : Reply.of( "Tá bom, não mandei." ) );
    }

    private Reply chooseFiles( final String to )
    {
        Assistant.chooseFiles( to );
        return Reply.of( "Escolha o arquivo." );
    }

    /** Files dropped on the shimeji. */
    static Reply dropped( final List<File> files, final List<RemotePeer> peers )
    {
        final String what = files.size( ) == 1 ? "\"" + shorter( files.get( 0 ).getName( ) ) + "\"" : "esses " + files.size( ) + " arquivos";
        return withPlace( null, peers, "Mando " + what + " para quem?", to -> sending( files, to ) );
    }

    private static Reply sending( final List<File> files, final String to )
    {
        Assistant.sendFiles( to, files, tell( ) );
        return Reply.of( "Mandando para " + ( to.equals( FileTransfer.PANEL ) ? "o painel" : to ) + "...", "enviar-arquivo" );
    }

    private static Consumer<String> tell( )
    {
        return text -> Assistant.say( text, null, "enviar-arquivo" );
    }

    private Reply lastDownload( final String to, final List<RemotePeer> peers )
    {
        final Optional<File> last = newestIn( Path.of( System.getProperty( "user.home" ), "Downloads" ) );
        if( last.isEmpty( ) )
        {
            return Reply.of( "Não achei nenhum arquivo em Downloads." );
        }
        final List<File> files = List.of( last.get( ) );
        if( to == null )
        {
            return dropped( files, peers );
        }
        // Says which one it is before it leaves this computer
        return Reply.choose( "O último é \"" + shorter( last.get( ).getName( ) ) + "\". Mando?", List.of( "Mandar", "Não" ),
                             i -> i == 0 ? sending( files, to ) : Reply.of( "Tá bom, não mandei." ) );
    }

    static Optional<File> newestIn( final Path folder )
    {
        try( Stream<Path> all = Files.list( folder ) )
        {
            return all.map( Path::toFile )
                      .filter( f -> f.isFile( ) && !f.isHidden( ) && f.length( ) > 0 )
                      .filter( f -> !f.getName( ).toLowerCase( Locale.ROOT ).matches( ".*\\.(crdownload|part|tmp|partial|ini)" ) )
                      .max( Comparator.comparingLong( File::lastModified ) );
        }
        catch( final IOException e )
        {
            log.log( Level.INFO, "Could not look in {0}", folder );
            return Optional.empty( );
        }
    }

    private static String shorter( final String name )
    {
        return name.length( ) > 50 ? name.substring( 0, 47 ) + "..." : name;
    }

    /** Opens the folder where the files from the other computers are. */
    String openReceived( )
    {
        try
        {
            final Path folder = FileTransfer.folder( config );
            Files.createDirectories( folder );
            Desktop.getDesktop( ).open( folder.toFile( ) );
            return "Abrindo os arquivos recebidos.";
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not open the received files", e );
            return "Não consegui abrir a pasta.";
        }
    }

    // ---------------------------------------------------------------- a picture of this screen

    /** The monitor where the mouse is, without the shimeji's bubble over it. */
    private Reply sendPrint( final String to )
    {
        assistant.closeChat( );
        final Timer later = new Timer( 400, e ->
        {
            try
            {
                final File picture = print( );
                Assistant.sendFiles( to, List.of( picture ), tell( ) );
            }
            catch( final IOException | RuntimeException error )
            {
                log.log( Level.WARNING, "No picture of the screen", error );
                Assistant.say( "Não consegui tirar o print.", null );
            }
        } );
        later.setRepeats( false );
        later.start( );
        return Reply.of( "" );
    }

    static File print( ) throws IOException
    {
        final List<ScreenGrabber.Monitor> all = ScreenGrabber.monitors( );
        if( all.isEmpty( ) )
        {
            throw new IOException( "no monitor" );
        }
        final POINT mouse = new POINT( );
        User32.INSTANCE.GetCursorPos( mouse );
        final ScreenGrabber.Monitor monitor = all.stream( )
                .filter( m -> mouse.x >= m.left( ) && mouse.x < m.left( ) + m.width( ) && mouse.y >= m.top( ) && mouse.y < m.top( ) + m.height( ) )
                .findFirst( ).orElse( all.get( 0 ) );
        final BufferedImage image = new BufferedImage( monitor.width( ), monitor.height( ), BufferedImage.TYPE_INT_RGB );
        final ScreenGrabber grabber = new ScreenGrabber( monitor, monitor.width( ) );
        try
        {
            final int[ ] pixels = new int[ monitor.width( ) * monitor.height( ) ];
            if( !grabber.grab( pixels ) )
            {
                throw new IOException( "Windows did not let it" );
            }
            image.setRGB( 0, 0, monitor.width( ), monitor.height( ), pixels, 0, monitor.width( ) );
        }
        finally
        {
            grabber.close( );
        }
        final Path folder = Files.createTempDirectory( "aizen-print" );
        final File file = folder.resolve( "print " + LocalDateTime.now( ).format( DateTimeFormatter.ofPattern( "yyyy-MM-dd HH-mm-ss" ) ) + ".png" ).toFile( );
        folder.toFile( ).deleteOnExit( );
        file.deleteOnExit( );
        if( !ImageIO.write( image, "png", file ) )
        {
            throw new IOException( "no PNG writer" );
        }
        return file;
    }
}
