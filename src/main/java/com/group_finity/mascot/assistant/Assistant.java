package com.group_finity.mascot.assistant;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.lock.LockService;
import com.group_finity.mascot.notify.ChatWindow;
import com.group_finity.mascot.notify.Notification;
import com.group_finity.mascot.notify.NotificationCenter;
import com.group_finity.mascot.notify.NotifyConfig;
import com.group_finity.mascot.notify.NotifyService;
import com.sun.jna.Platform;

/**
 * The shimeji as an assistant: it runs short requests, said out loud (see {@link VoiceService}),
 * typed in its speech bubble or sent by the Shimeji-ee of another computer (through your server),
 * and answers in its speech bubble.
 *
 * Only the actions of a fixed list can run, and another computer can only run the ones
 * listed in servidor.permitir.
 */
public final class Assistant
{
    private static final Logger log = Logger.getLogger( Assistant.class.getName( ) );

    /** Setting in conf/settings.properties: listen to the microphone. */
    private static final String VOICE_SETTING = "VoiceCommands";
    /** The answer to "can I listen?", kept with the user's settings: asked only once. */
    private static final String VOICE_ANSWER = "voz.ativada";

    /** What other computers may ask when servidor.permitir is empty. */
    private static final List<String> DEFAULT_REMOTE = List.of( "anydesk", "travar", "status", "mensagem", "chamar", "aviso",
            "conversa", "vibrar", "claude_tela", "claude_clique", "claude_texto", "claude_tecla" );

    /** Actions that take a few seconds: never run on the Swing thread. */
    private static final Set<String> SLOW = Set.of( "clima", "agenda", "reuniao", "servidor", "builds", "email_novo", "email_ler", "seguranca", "tela_travada_sim", "tela_travada_nao", "remoto_abrir", "claude_tela", "claude_clique", "claude_texto", "claude_tecla" );

    /** What the shimeji does while it gives each answer (pictures in img/Aizen/gestos). "" = goes on with what it is doing. */
    private static final Map<String, String> GESTURES = Map.ofEntries(
            Map.entry( "hora", "hora" ), Map.entry( "data", "hora" ), Map.entry( "agenda", "agenda" ), Map.entry( "reuniao", "agenda" ),
            Map.entry( "lembretes", "despertador" ), Map.entry( "email_novo", "email" ), Map.entry( "email_ler", "email" ),
            Map.entry( "servidor", "servidor" ), Map.entry( "builds", "servidor" ), Map.entry( "travar", "travar-pc" ), Map.entry( "ligar", "ligar-pc" ),
            Map.entry( "seguranca", "guarda" ), Map.entry( "status", "notebook" ), Map.entry( "anydesk", "luneta" ), Map.entry( "versao", "atualizar" ),
            Map.entry( "recebidos", "receber-arquivo" ), Map.entry( "obrigado", "reverencia" ), Map.entry( "vem", "" ) );

    // "em 20 min", "daqui a 1h", "em uma hora e meia", "em 2 horas e 30 minutos"
    private static final Pattern REMIND_IN = Pattern.compile(
            "^(?:me )?lembr(?:a|e|ar)(?: me)? (?:em|daqui a|daqui|dentro de) (.+?) ?(minutos|minuto|mins|min|horas|hora|h)"
            + "(?: e (meia|.+? ?(?:minutos|minuto|mins|min)))?(?: (?:(?:de|que|pra|para|do|da) )?(.+))?$" );
    // "as 17", "as 17h30" ("17:30" is "17 30" once normalized), "as 5 da tarde"
    private static final Pattern REMIND_AT = Pattern.compile(
            "^(?:me )?lembr(?:a|e|ar)(?: me)? (?:as|a) (\\d{1,2})(?:h? ?(\\d{2})|h)?(?: horas?)?(?: (?:da|de) (manha|tarde|noite|madrugada))?"
            + "(?: (?:(?:de|que|pra|para|do|da) )?(.+))?$" );
    private static final Pattern FOCUS = Pattern.compile(
            "^(?:modo foco|foco|ativa o modo foco|liga o modo foco)(?: (?:de |por )?(.+?) (minuto|minutos|hora|horas))?$" );

    private static Assistant instance;

    private final Map<String, AssistantAction> actions = new LinkedHashMap<>( );
    /** The other computers connected to the same server; changes while running. */
    private volatile List<RemotePeer> peers = List.of( );
    private final Set<String> remoteAllowed = new LinkedHashSet<>( );
    /** Programs and sites from abrir.* in the settings: id -> name shown in the menu. */
    private final Map<String, String> customOpens = new LinkedHashMap<>( );
    private final NotifyConfig config;
    private final Reminders reminders;
    private final Agenda agenda;
    private final Sharing sharing;
    private final Weather weather;
    private ServerLink link;
    /** Connected to the server with the password typed (until then it asks again now and then). */
    private boolean connected;
    /** Changes with every question in the bubble, so a timeout only closes an unanswered one. */
    private int promptSeq;
    private Timer retryTimer;

    private VoiceService voice;
    private ChatWindow chat;
    private Mascot chatMascot;

    /** Result of a command sent through the API: HTTP status and the shimeji's answer. */
    public record Result( int status, String reply )
    {
    }

    /**
     * The answer to a request.
     *
     * @param text     what the shimeji says now ("" = nothing; the answer comes later in a bubble)
     * @param followUp when not null, the shimeji asks text as a question and this gets the answer
     * @param options  when not null, the buttons under the question; choice gets the one clicked
     * @param gesture  what the shimeji does while it says it, null = only talks
     */
    record Reply( String text, Function<String, String> followUp, List<String> options, IntFunction<Reply> choice, String gesture )
    {
        Reply( final String text, final Function<String, String> followUp )
        {
            this( text, followUp, null, null, followUp == null ? null : "ouvindo" );
        }

        static Reply of( final String text, final String gesture )
        {
            return new Reply( text, null, null, null, gesture );
        }

        static Reply of( final String text )
        {
            return new Reply( text, null );
        }

        static Reply choose( final String question, final List<String> options, final IntFunction<Reply> choice )
        {
            return new Reply( question, null, List.copyOf( options ), choice, "pensando" );
        }
    }

    private Assistant( final NotifyConfig config )
    {
        this.config = config;
        remoteAllowed.addAll( config.getList( "servidor.permitir" ).isEmpty( ) ? DEFAULT_REMOTE : config.getList( "servidor.permitir" ) );
        // Always allowed: talking and nudging; remote access and the Claude actions check their own settings
        remoteAllowed.addAll( List.of( "conversa", "vibrar", "arquivo", "remoto_abrir", "claude_tela", "claude_clique", "claude_texto", "claude_tecla" ) );
        reminders = new Reminders( config.getDir( ) );
        agenda = new Agenda( config.getDir( ) );
        sharing = new Sharing( config, this );
        weather = new Weather( config );
        link = newLink( "" ); // connected once the password is typed

        addBuiltInActions( );
        addOpenActions( );
    }

    private String machineName( )
    {
        return config.get( "servidor.nome", "" ).toLowerCase( Locale.ROOT );
    }

    private E2E identity;

    /** This computer's identity for the end-to-end encryption, made on the first use. */
    private synchronized E2E identity( )
    {
        if( identity == null )
        {
            try
            {
                identity = new E2E( new E2E.Store( )
                {
                    @Override
                    public String get( final String key )
                    {
                        return config.get( key, "" );
                    }

                    @Override
                    public void set( final String key, final String value )
                    {
                        try
                        {
                            config.set( key, value );
                        }
                        catch( final IOException e )
                        {
                            throw new java.io.UncheckedIOException( e );
                        }
                    }

                    @Override
                    public byte[ ] protect( final byte[ ] data )
                    {
                        return Platform.isWindows( ) ? com.sun.jna.platform.win32.Crypt32Util.cryptProtectData( data ) : data;
                    }

                    @Override
                    public byte[ ] unprotect( final byte[ ] data )
                    {
                        return Platform.isWindows( ) ? com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData( data ) : data;
                    }
                } );
                log.log( Level.INFO, "Key of this computer: {0}", identity.fingerprint( ) );
            }
            catch( final java.security.GeneralSecurityException e )
            {
                throw new IllegalStateException( "No X25519 in this Java", e );
            }
        }
        return identity;
    }

    /** The server gives another key for a computer: only the user may trust it (it may be somebody in the middle). */
    private void askAboutKey( final String computer, final String key )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            if( !openServerChat( null ) )
            {
                final Timer later = new Timer( 60_000, e -> askAboutKey( computer, key ) ); // the bubble is busy: in a minute
                later.setRepeats( false );
                later.start( );
                return;
            }
            chat.ask( "A chave de cifra do computador " + computer + " mudou.\n"
                      + "Se você reinstalou o Aizen lá, é normal. Se não, alguém pode estar no meio.\n"
                      + "Pergunte ao Aizen de " + computer + ", lá mesmo: \"qual a sua chave\".\n"
                      + "Se ele disser " + E2E.fingerprint( key ) + ", digite sim para confiar.",
                      false, "", answer ->
            {
                if( clean( answer ).startsWith( "sim" ) )
                {
                    identity( ).trust( computer, key );
                    chat.say( "Pronto, confio na chave nova de " + computer + "." );
                }
                else
                {
                    chat.say( "Não confio. Nada vai cifrado para " + computer + " até você confirmar (eu pergunto de novo quando abrir)." );
                }
                closeChatLater( 5000 );
            } );
        } );
    }

    private ServerLink newLink( final String token )
    {
        return new ServerLink( config.get( "servidor.url", "" ), token, machineName( ), identity( ), new ServerLink.Handler( )
        {
            @Override
            public void keyChanged( final String computer, final String key )
            {
                askAboutKey( computer, key );
            }

            @Override
            public void moved( final String address, final String token )
            {
                SwingUtilities.invokeLater( ( ) ->
                {
                    try
                    {
                        config.set( "servidor.url", address );
                    }
                    catch( final IOException e )
                    {
                        log.log( Level.WARNING, "Could not save the new address of the server", e );
                        return;
                    }
                    connect( token );
                } );
            }

            @Override
            public String run( final String action, final AssistantAction.Args args )
            {
                return runFromServer( action, args );
            }

            @Override
            public void computers( final List<String> names )
            {
                setPeers( names );
            }

            @Override
            public void version( final Updater.Version version )
            {
                Updater.consider( version, link, config );
            }

            @Override
            public void approved( )
            {
                say( "Fui aprovado no servidor!", "Agora falo com os outros computadores.", "comemorar" );
            }

            @Override
            public void lostAccess( final boolean removed, final String message )
            {
                RemoteHost.closeAll( );
                setPeers( List.of( ) );
                SwingUtilities.invokeLater( ( ) -> connected = false );
                if( removed )
                {
                    try
                    {
                        config.set( "servidor.token.cifrado", "" ); // that key is no good anymore
                        config.set( "servidor.token.windows", "" );
                    }
                    catch( final IOException e )
                    {
                        log.log( Level.WARNING, "Could not clear the server key", e );
                    }
                    say( message, "Se quiser entrar de novo, é só digitar a senha." );
                    SwingUtilities.invokeLater( ( ) ->
                    {
                        final Timer later = new Timer( 8000, e -> askPasswordAgain( ) );
                        later.setRepeats( false );
                        later.start( );
                    } );
                }
                else
                {
                    say( message, "Fico sem o servidor até ser reativado no painel." );
                }
            }
        } );
    }

    /**
     * The other computers, and how each is said: "em casa", "pro pedro", "o pedro"...
     * (computador.<name>.fala in the settings replaces the usual forms).
     */
    private void setPeers( final List<String> names )
    {
        final List<RemotePeer> list = new ArrayList<>( );
        for( final String name : names )
        {
            final String configured = config.get( "computador." + name + ".fala", "" );
            final List<String> spoken = new ArrayList<>( );
            final String forms = configured.isEmpty( ) ? "em %s|no %s|na %s|pro %s|pra %s|o %s|a %s|ao %s|à %s|do %s|da %s|de %s" : configured;
            // "pedrotrabalho" is also "trabalho": a word that people say, and that the voice knows
            final String place = place( name, names );
            if( place != null && !place.equals( "casa" ) )
            {
                spoken.add( "no " + place );
            }
            for( final String called : place == null ? List.of( name ) : List.of( place, name ) )
            {
                for( final String form : forms.split( "\\|" ) )
                {
                    final String said = clean( form.replace( "%s", called ) );
                    if( !said.isEmpty( ) && !spoken.contains( said ) )
                    {
                        spoken.add( said );
                    }
                }
            }
            list.add( new RemotePeer( name, spoken ) );
        }
        peers = List.copyOf( list );
        log.log( Level.INFO, "Other computers on the server: {0}", names );
        // The voice recognizer knows only the phrases it was started with
        synchronized( this )
        {
            if( voice != null )
            {
                stopVoice( );
                startVoice( false, false );
            }
        }
    }

    /** The place in a computer's name ("pedrocasa" -> "casa"), when no other computer has the same; or null. */
    static String place( final String name, final List<String> all )
    {
        for( final String place : List.of( "trabalho", "casa", "escritório", "notebook", "loja", "quarto", "sala" ) )
        {
            final String plain = normalize( place );
            if( name.contains( plain ) && all.stream( ).filter( other -> other.contains( plain ) ).count( ) == 1 )
            {
                return place;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- start

    /** Starts the assistant (and the voice commands, when switched on). Never throws. */
    public static synchronized void start( )
    {
        if( instance != null )
        {
            return;
        }
        try
        {
            instance = new Assistant( NotifyConfig.load( ) );
            final Assistant assistant = instance;
            log.log( Level.INFO, "Assistant ready: {0} actions", assistant.actions.size( ) );
            // The server's key was kept by Windows the first time: connect without asking anything
            final String saved = assistant.windowsToken( );
            if( saved != null )
            {
                assistant.connect( saved );
            }
            if( Updater.started( assistant.config.getDir( ) ) )
            {
                say( "Me atualizei! Já estou na versão nova.", null, "atualizar" );
            }
            SwingUtilities.invokeLater( ( ) ->
            {
                Companion.start( assistant.config, assistant.reminders );
                assistant.weather.start( );
                CursorPlay.start( );
            } );
            // When it opens: the microphone as it was left (a question only the first time), then the server's password (if a server is set)
            final Timer later = new Timer( 10000, e -> assistant.askPasswordAtStart( 1 ) );
            later.setRepeats( false );
            later.start( );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.SEVERE, "Assistant not started", e );
        }
    }

    private static synchronized Assistant get( )
    {
        return instance;
    }

    // ---------------------------------------------------------------- connecting to the server

    /** The user's name for the greetings ("Oi Pedro"), or empty. */
    private static String greetingName( )
    {
        final String name = LockService.userName( );
        return name.isEmpty( ) ? "" : " " + name;
    }

    /** Opens the bubble for a server conversation, when nothing else is using it; false if not now. */
    private boolean openServerChat( final Mascot mascot )
    {
        if( chat != null || LockService.isBusy( ) )
        {
            return false;
        }
        openChat( mascot, false );
        if( chat == null )
        {
            return false;
        }
        chat.setOnCancel( ( ) ->
        {
            chat.setOnCancel( null );
            promptSeq++;
            chat.say( "Tá bom! Daqui a pouco eu pergunto de novo." );
            closeChatLater( 3000 );
            scheduleRetry( );
        } );
        return true;
    }

    /**
     * When Shimeji-ee opens: "Oi Pedro, digita sua senha para acessar o servidor". The token is
     * kept encrypted with that password, so without it there is no connection to the server.
     * Waits while the password lock is asking its own password.
     */
    private void askPasswordAtStart( final int attempt )
    {
        if( attempt > 20 )
        {
            return;
        }
        final Boolean answered = voiceAnswer( );
        if( answered != null )
        {
            if( answered && attempt == 1 )
            {
                startVoice( false, false ); // without a microphone it does not complain every time it opens
            }
            if( connected || config.get( "servidor.url", "" ).isEmpty( ) )
            {
                return; // nothing to ask
            }
        }
        if( !openServerChat( null ) )
        {
            final Timer retry = new Timer( 15000, e -> askPasswordAtStart( attempt + 1 ) );
            retry.setRepeats( false );
            retry.start( );
            return;
        }
        if( answered != null )
        {
            afterVoiceQuestion( answered );
            return;
        }
        // Only the first time: listen to the microphone?
        final List<String> options = List.of( "Sim, ouvir", "Não, só texto" );
        final int seq = ++promptSeq;
        final Timer noAnswer = new Timer( 60_000, e ->
        {
            if( chat != null && promptSeq == seq )
            {
                promptSeq++;
                afterVoiceQuestion( false ); // nobody there: asked again the next time
            }
        } );
        noAnswer.setRepeats( false );
        noAnswer.start( );
        chat.choose( "Oi" + greetingName( ) + "! Quer que eu fique ouvindo o microfone para comandos de voz?\n"
                     + "(o áudio não sai do computador; depois muda no menu, em Escutar comandos de voz)", options, choice ->
        {
            if( promptSeq != seq )
            {
                return;
            }
            promptSeq++;
            final boolean listen = choice == 0;
            applyVoice( listen );
            afterVoiceQuestion( listen );
        } );
    }

    /** What was answered about the microphone, or null if it was never asked. */
    private Boolean voiceAnswer( )
    {
        final String kept = config.get( VOICE_ANSWER, "" );
        if( !kept.isEmpty( ) )
        {
            return Boolean.valueOf( kept );
        }
        // Older versions kept it with the program, where "false" could also mean "nobody answered"
        if( Boolean.parseBoolean( Main.getInstance( ).getProperties( ).getProperty( VOICE_SETTING, "false" ) ) )
        {
            rememberVoice( true );
            return true;
        }
        return null;
    }

    private void rememberVoice( final boolean listen )
    {
        Main.getInstance( ).getProperties( ).setProperty( VOICE_SETTING, String.valueOf( listen ) );
        Main.getInstance( ).saveSettings( );
        try
        {
            config.set( VOICE_ANSWER, String.valueOf( listen ) );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save the answer about the microphone", e );
        }
    }

    /** Microphone on or off, remembered for the next time. */
    private void applyVoice( final boolean listen )
    {
        rememberVoice( listen );
        if( listen )
        {
            startVoice( false, true );
        }
        else
        {
            stopVoice( );
        }
    }

    /** Then the server's password, if a server is set; otherwise the bubble closes. */
    private void afterVoiceQuestion( final boolean listening )
    {
        if( chat == null )
        {
            return;
        }
        if( config.get( "servidor.url", "" ).isEmpty( ) )
        {
            chat.say( listening ? "Tô ouvindo! Me chame de Aizen." : "Tá bom, sem microfone. Pode me pedir digitando." );
            closeChatLater( 3000 );
            return;
        }
        if( connected )
        {
            chat.say( listening ? "Tô ouvindo! Me chame de Aizen." : "Tá bom, sem microfone. Pode me pedir digitando." );
            closeChatLater( 3000 );
            return;
        }
        askServerPassword( );
    }

    /** The server's password, only when there is no key kept yet (the first time). */
    private void askServerPassword( )
    {
        if( config.get( "servidor.token.cifrado", "" ).isEmpty( ) || machineName( ).isEmpty( ) )
        {
            askJoin( config.get( "servidor.url", "" ), 1 ); // first time on this computer
        }
        else
        {
            askUnlock( 1 ); // a key from an older version, kept with the password: once more
        }
    }

    private void askUnlock( final int tries )
    {
        final int seq = waitAnswer( );
        chat.ask( "Oi" + greetingName( ) + ", digita sua senha para acessar o servidor, por favor.", true, "", password ->
        {
            if( promptSeq != seq )
            {
                return;
            }
            promptSeq++;
            chat.say( "Conferindo..." );
            CompletableFuture.supplyAsync( ( ) ->
            {
                try
                {
                    return TokenVault.unlock( config.get( "servidor.token.cifrado", "" ), password );
                }
                catch( final java.security.GeneralSecurityException e )
                {
                    log.log( Level.WARNING, "Could not read the encrypted token", e );
                    return null;
                }
            } ).thenAccept( token -> SwingUtilities.invokeLater( ( ) ->
            {
                if( chat == null )
                {
                    return;
                }
                if( token != null )
                {
                    keepToken( token, password );
                    connect( token );
                    chat.say( "Pronto, conectado ao servidor!\nNão vou pedir essa senha de novo." );
                    closeChatLater( 2500 );
                }
                else if( tries >= 5 )
                {
                    chat.say( "Senha errada de novo. Daqui a pouco eu pergunto outra vez." );
                    closeChatLater( 4000 );
                    scheduleRetry( );
                }
                else
                {
                    chat.say( "Senha errada." );
                    final Timer again = new Timer( 1500, e -> askUnlock( tries + 1 ) );
                    again.setRepeats( false );
                    again.start( );
                }
            } ) );
        } );
    }

    /**
     * First time on a computer (or "Conectar ao servidor..."): the name of this computer,
     * then the server's password; the server gives the token, kept encrypted with the password.
     */
    private void askJoin( final String url, final int tries )
    {
        if( machineName( ).isEmpty( ) )
        {
            final String suggestion = System.getProperty( "user.name", "" ).toLowerCase( Locale.ROOT );
            final int nameSeq = waitAnswer( );
            chat.ask( "Oi! Qual nome eu uso para este computador?\n(ex.: trabalho, casa, ana)", false, suggestion, answer ->
            {
                if( promptSeq != nameSeq )
                {
                    return;
                }
                promptSeq++;
                final String name = clean( answer ).replace( " ", "" );
                if( name.isEmpty( ) )
                {
                    chat.say( "Preciso de um nome." );
                    closeChatLater( 3000 );
                    return;
                }
                if( save( "servidor.nome", name ) )
                {
                    askJoin( url, tries );
                }
            } );
            return;
        }
        final int seq = waitAnswer( );
        chat.ask( "Oi" + greetingName( ) + ", digita a senha do servidor do Aizen, por favor.", true, "", password ->
        {
            if( promptSeq != seq )
            {
                return;
            }
            promptSeq++;
            join( url, password, null, tries );
        } );
    }

    /** The second step: the code of the authenticator app that also opens the panel. */
    private void askCode( final String url, final String password, final String problem, final int tries )
    {
        final int seq = waitAnswer( );
        chat.ask( problem + "Agora o código do autenticador do celular.\n(sem ele? aperte Enter e aprove este computador no painel)", false, "", code ->
        {
            if( promptSeq != seq )
            {
                return;
            }
            promptSeq++;
            join( url, password, code.strip( ), tries );
        } );
    }

    private void join( final String url, final String password, final String code, final int tries )
    {
        chat.say( "Entrando no servidor..." );
        CompletableFuture.supplyAsync( ( ) -> ServerLink.login( url, machineName( ), password, code ) ).thenAccept( login -> SwingUtilities.invokeLater( ( ) ->
        {
            if( chat == null )
            {
                return;
            }
            if( login.token( ) == null && login.needsCode( ) && tries < 5 )
            {
                askCode( url, password, code == null ? "" : login.error( ) + " Espere o próximo.\n", tries + 1 );
                return;
            }
            if( login.token( ) == null )
            {
                chat.say( login.error( ) );
                if( tries < 5 && login.error( ).startsWith( "Senha errada" ) )
                {
                    final Timer again = new Timer( 1500, e -> askJoin( url, tries + 1 ) );
                    again.setRepeats( false );
                    again.start( );
                }
                else
                {
                    closeChatLater( 5000 );
                    scheduleRetry( );
                }
                return;
            }
            try
            {
                config.set( "servidor.url", url );
                if( !config.get( "servidor.token", "" ).isEmpty( ) )
                {
                    config.set( "servidor.token", "" ); // never kept in plain text
                }
                keepToken( login.token( ), password );
            }
            catch( final IOException e )
            {
                log.log( Level.WARNING, "Could not save the server settings", e );
                chat.say( "Não consegui salvar as configurações." );
                closeChatLater( 3000 );
                return;
            }
            connect( login.token( ) );
            chat.say( login.waiting( ) ? "Quase! Falta aprovar o computador \"" + machineName( ) + "\" no painel do servidor.\nEu espero, e aviso quando der certo."
                                       : "Pronto! Este computador é \"" + machineName( ) + "\" no servidor.\nNão vou pedir essa senha de novo." );
            closeChatLater( login.waiting( ) ? 10_000 : 6000 );
        } ) );
    }

    /**
     * Starts the one-minute wait for the question just asked: with no answer, the bubble
     * closes (the shimeji walks again) and the password is asked again later.
     */
    private int waitAnswer( )
    {
        final int seq = ++promptSeq;
        final Timer noAnswer = new Timer( 60_000, e ->
        {
            if( chat != null && promptSeq == seq )
            {
                promptSeq++;
                closeChat( );
                scheduleRetry( );
            }
        } );
        noAnswer.setRepeats( false );
        noAnswer.start( );
        return seq;
    }

    /** Not connected yet: the password is asked again after servidor.lembrar.minutos (default 5). */
    private void scheduleRetry( )
    {
        if( connected || config.get( "servidor.url", "" ).isEmpty( ) )
        {
            return;
        }
        if( retryTimer != null )
        {
            retryTimer.stop( );
        }
        final int minutes = Math.max( 1, config.getInt( "servidor.lembrar.minutos", 5 ) );
        retryTimer = new Timer( minutes * 60_000, e -> askPasswordLater( ) );
        retryTimer.setRepeats( false );
        retryTimer.start( );
    }

    private void askPasswordLater( )
    {
        if( connected )
        {
            return;
        }
        if( !openServerChat( null ) )
        {
            // Busy (another conversation, or the lock asking its password): a little later
            retryTimer = new Timer( 20_000, e -> askPasswordLater( ) );
            retryTimer.setRepeats( false );
            retryTimer.start( );
            return;
        }
        askServerPassword( );
    }

    /** After being removed from the server: the password again (the name and address are kept). */
    private void askPasswordAgain( )
    {
        if( openServerChat( null ) )
        {
            askJoin( config.get( "servidor.url", "" ), 1 );
        }
    }

    /**
     * Keeps the server's key so the password is typed only once: on Windows protected by
     * Windows itself (DPAPI: only this Windows account on this computer can read it, a copied
     * file is useless); elsewhere encrypted with the password (then it is asked when it opens).
     */
    private void keepToken( final String token, final String password )
    {
        try
        {
            if( Platform.isWindows( ) )
            {
                final byte[] sealed = com.sun.jna.platform.win32.Crypt32Util.cryptProtectData( token.getBytes( StandardCharsets.UTF_8 ) );
                config.set( "servidor.token.windows", java.util.Base64.getEncoder( ).encodeToString( sealed ) );
                if( !config.get( "servidor.token.cifrado", "" ).isEmpty( ) )
                {
                    config.set( "servidor.token.cifrado", "" );
                }
            }
            else
            {
                config.set( "servidor.token.cifrado", TokenVault.lock( token, password ) );
            }
        }
        catch( final IOException | java.security.GeneralSecurityException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not keep the server key", e );
        }
    }

    /** The key kept by Windows, or null (none yet, or another Windows account / computer). */
    private String windowsToken( )
    {
        final String kept = config.get( "servidor.token.windows", "" );
        if( kept.isEmpty( ) || !Platform.isWindows( ) )
        {
            return null;
        }
        try
        {
            return new String( com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData( java.util.Base64.getDecoder( ).decode( kept ) ),
                               StandardCharsets.UTF_8 );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "The kept server key cannot be read here (another computer or Windows account?)", e );
            return null;
        }
    }

    /**
     * The password lock is about to ask its password: any bubble of the assistant closes, so
     * the lock's bubble alone has the keyboard. Questions not answered come back later.
     */
    public static void yieldToLock( )
    {
        final Assistant assistant = get( );
        if( assistant == null || assistant.chat == null )
        {
            return;
        }
        assistant.promptSeq++;
        assistant.closeChat( );
        assistant.scheduleRetry( );
    }

    private boolean save( final String key, final String value )
    {
        try
        {
            config.set( key, value );
            return true;
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save " + key, e );
            chat.say( "Não consegui salvar as configurações." );
            closeChatLater( 3000 );
            return false;
        }
    }

    private void connect( final String token )
    {
        connected = true;
        if( retryTimer != null )
        {
            retryTimer.stop( );
        }
        link.stop( );
        link = newLink( token );
        link.start( );
    }

    /** Right-click menu: connect (again) to the server: address, name of this computer, password. */
    public static void setupServer( final Mascot mascot )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant == null || !assistant.openServerChat( mascot ) )
            {
                return;
            }
            final String current = assistant.config.get( "servidor.url", "" );
            if( current.startsWith( "http" ) )
            {
                assistant.askNameAndJoin( current );
                return;
            }
            assistant.chat.ask( "Qual o endereço do servidor do Aizen?\n(ex.: https://aizen.seudominio.com.br)", false, current, answer ->
            {
                final String address = answer.strip( );
                if( !address.startsWith( "http" ) )
                {
                    assistant.chat.say( "Isso não parece um endereço (começa com https://)." );
                    assistant.closeChatLater( 3000 );
                    return;
                }
                assistant.askNameAndJoin( address );
            } );
        } );
    }

    /** Without HTTPS the password and the screens would go open through the internet: only on the home network. */
    private static boolean isSafeAddress( final String address )
    {
        try
        {
            final URI uri = URI.create( address );
            final String host = uri.getHost( );
            if( host == null )
            {
                return false;
            }
            return "https".equalsIgnoreCase( uri.getScheme( ) )
                   || "http".equalsIgnoreCase( uri.getScheme( ) )
                      && ( !host.contains( "." ) && !host.contains( ":" ) || host.endsWith( ".local" ) || host.endsWith( ".lan" )
                           || host.matches( "(127|10)(\\.\\d{1,3}){3}|192\\.168(\\.\\d{1,3}){2}|172\\.(1[6-9]|2\\d|3[01])(\\.\\d{1,3}){2}" )
                           || host.equals( "[::1]" ) );
        }
        catch( final IllegalArgumentException e )
        {
            return false;
        }
    }

    private void askNameAndJoin( final String address )
    {
        if( !isSafeAddress( address ) )
        {
            chat.say( "Use um endereço que começa com https://. Sem isso, a senha iria aberta pela internet." );
            save( "servidor.url", "" ); // asks for the address again the next time
            closeChatLater( 6000 );
            return;
        }
        final String name = machineName( );
        final String suggestion = name.isEmpty( ) ? System.getProperty( "user.name", "" ).toLowerCase( Locale.ROOT ) : name;
        chat.ask( "Qual nome eu uso para este computador?\n(ex.: trabalho, casa, ana)", false, suggestion, nameAnswer ->
        {
            final String newName = clean( nameAnswer ).replace( " ", "" );
            if( newName.isEmpty( ) )
            {
                chat.say( "Preciso de um nome." );
                closeChatLater( 3000 );
                return;
            }
            if( save( "servidor.nome", newName ) )
            {
                askJoin( address, 1 );
            }
        } );
    }

    // ---------------------------------------------------------------- actions

    private void addBuiltInActions( )
    {
        add( "hora", "diz que horas são", List.of( "que horas são", "que hora é", "me diz a hora", "hora" ),
             args -> "São " + LocalTime.now( ).format( DateTimeFormatter.ofPattern( "HH:mm" ) ) + "." );

        add( "data", "diz que dia é hoje", List.of( "que dia é hoje", "qual é a data de hoje", "data" ),
             args -> "Hoje é " + LocalDate.now( ).format( DateTimeFormatter.ofPattern( "EEEE, d 'de' MMMM", Locale.forLanguageTag( "pt-BR" ) ) ) + "." );

        add( "clima", "diz como está o clima",
             List.of( "como está o clima", "como tá o clima", "como está o tempo", "previsão do tempo", "vai chover hoje", "vai chover", "clima" ),
             args ->
             {
                 final Weather.Report report = weather.now( );
                 return report.title( ) + "\n" + report.message( );
             } );

        add( "agenda", "diz seus compromissos de hoje (Outlook)",
             List.of( "o que eu tenho hoje", "qual é a minha agenda", "minha agenda", "agenda de hoje", "agenda" ),
             args -> agenda.today( ) );

        add( "reuniao", "diz sua próxima reunião (Outlook)",
             List.of( "qual é a minha próxima reunião", "minha próxima reunião", "próxima reunião", "reunião" ),
             args -> agenda.next( ) );

        add( "lembretes", "lista seus lembretes",
             List.of( "quais são os meus lembretes", "meus lembretes", "lembretes" ), args -> reminders.describe( ) );

        add( "apagar_lembretes", "apaga todos os lembretes",
             List.of( "apaga os lembretes", "apaga todos os lembretes", "cancela os lembretes" ), args -> reminders.clear( ) );

        add( "fimfoco", "encerra o modo foco", List.of( "fim do foco", "acabou o foco", "termina o foco", "sai do modo foco" ),
             args -> Companion.endFocus( ) );

        add( "anydesk", "abre o AnyDesk",
             List.of( "abre o acesso remoto", "abrir o acesso remoto", "abre o anydesk", "anydesk" ), args -> openAnyDesk( ) );

        if( Platform.isWindows( ) )
        {
            add( "travar", "trava o computador (tela de bloqueio do Windows)",
                 List.of( "trava o computador", "bloqueia o computador", "bloqueia a tela", "travar" ),
                 args -> com.sun.jna.platform.win32.User32.INSTANCE.LockWorkStation( ).booleanValue( )
                         ? "Computador travado." : "Não consegui travar o computador." );
        }

        if( Platform.isWindows( ) && LockedScreen.isAvailable( ) )
        {
            // Only asked here: Windows asks for the administrator, and somebody has to be in front of it.
            // The "no" ones first: "não deixa acessar com a tela travada" also has the "yes" words
            add( "tela_travada_nao", "não deixa o acesso remoto ver a tela travada",
                 List.of( "não deixa acessar com a tela travada", "desliga o acesso com a tela travada", "tira o acesso com a tela travada",
                          "sai da tela de bloqueio" ),
                 args -> args.from( ) == null ? LockedScreen.remove( ) : "Isso só pedindo no próprio computador." );

            add( "tela_travada_sim", "deixa o acesso remoto ver e usar a tela travada (como o AnyDesk)",
                 List.of( "deixa acessar com a tela travada", "acesso remoto com a tela travada", "liga o acesso com a tela travada",
                          "quero acessar com a tela travada" ),
                 args -> args.from( ) == null ? LockedScreen.install( ) : "Isso só pedindo no próprio computador." );
        }

        add( "status", "diz se o computador está ligado, em uso ou travado",
             List.of( "como está o computador", "como tá o computador", "status do computador", "status" ),
             args -> PcStatus.describe( ) );

        add( "ligar", "liga outro computador (pelo servidor)", List.of( "liga o computador", "ligar o computador" ),
             args -> "Eu já estou ligado!" );

        add( "servidor", "diz como está o servidor (Coolify)",
             List.of( "como está o servidor", "como tá o servidor", "status do servidor", "servidor" ), args -> link.serverStatus( ) );

        add( "vem", "vem até a seta do mouse", List.of( "vem aqui", "vem cá", "chega aqui", "vem" ),
             args ->
             {
                 final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
                 return mascot != null && mascot.chaseMouse( ) ? "Tô indo!" : "Agora não consigo ir.";
             } );

        add( "comandos", "lista o que eu sei fazer",
             List.of( "o que você sabe fazer", "quais são os comandos", "ajuda", "comandos" ), args -> describeCommands( ) );

        add( "parar", "para de escutar o microfone", List.of( "para de escutar", "pare de escutar", "desliga o microfone" ),
             args ->
             {
                 setVoiceEnabled( false );
                 return "Parei de escutar. Pra ligar de novo, clique em mim com o botão direito.";
             } );

        add( "obrigado", "de nada", List.of( "obrigado", "obrigada", "valeu" ), args -> "De nada!" );

        // His games: the "não" ones first, because "não deixa brincar..." also has "deixa brincar..."
        add( "seta_nao", "para de brincar com a seta do mouse",
             List.of( "para de brincar com a seta", "não brinca com a seta", "não brinca com o mouse", "para de brincar com o mouse" ),
             args -> args.from( ) != null ? "Isso só pedindo no próprio computador." : playSetting( CursorPlay.SETTING, false ) );
        add( "seta_sim", "brinca com a seta do mouse",
             List.of( "pode brincar com a seta", "brinca com a seta", "brinca com o mouse", "pode brincar com o mouse" ),
             args -> args.from( ) != null ? "Isso só pedindo no próprio computador." : playSetting( CursorPlay.SETTING, true ) );
        add( "janelas_nao", "para de empurrar as janelas",
             List.of( "para de empurrar as janelas", "não empurra as janelas", "para de jogar as janelas", "não joga as janelas" ),
             args -> args.from( ) != null ? "Isso só pedindo no próprio computador." : playSetting( "Throwing", false ) );
        add( "janelas_sim", "empurra as janelas",
             List.of( "pode empurrar as janelas", "empurra as janelas", "pode jogar as janelas", "joga as janelas" ),
             args -> args.from( ) != null ? "Isso só pedindo no próprio computador." : playSetting( "Throwing", true ) );

        // Only through the API (from other computers or the server): no phrases of their own
        add( "mensagem", "mostra uma mensagem de outro computador", List.of( ), args ->
        {
            final String from = args.from( ) == null ? "alguém" : args.from( );
            if( args.text( ) == null || args.text( ).isBlank( ) )
            {
                return "A mensagem veio vazia.";
            }
            sayFrom( "mensagem", from, args.text( ) );
            Companion.react( "feliz" );
            return "Entreguei a mensagem.";
        } );

        add( "chamar", "avisa que alguém está chamando", List.of( ), args ->
        {
            final String from = args.from( ) == null ? "Alguém" : args.from( );
            sayFrom( "mensagem", from + " está te chamando!", args.text( ) );
            final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
            if( mascot != null && !mascot.hasGesture( "megafone" ) )
            {
                mascot.chaseMouse( );
            }
            return "Avisei!";
        } );

        add( "conversa", "uma mensagem da conversa com outro computador", List.of( ), args ->
        {
            final String from = args.from( ) == null ? "alguém" : args.from( );
            SwingUtilities.invokeLater( ( ) -> ConversationWindow.received( from, args.text( ) == null ? "" : args.text( ),
                                                                            ( action, text ) -> link.send( from, action, text ) ) );
            return "ok";
        } );

        add( "vibrar", "faz o Aizen tremer, como o antigo MSN", List.of( ), args ->
        {
            SwingUtilities.invokeLater( ( ) -> Companion.nudged( args.from( ) ) );
            return "ok";
        } );

        // The fingerprint of this computer's own key: compared on the other computer when it asks to trust a key
        add( "chave", "diz a chave de cifra deste computador",
             List.of( "qual a sua chave", "qual é a sua chave", "sua chave de cifra", "minha chave de cifra", "chave de cifra" ),
             args -> "Minha chave de cifra: " + identity( ).fingerprint( ) );

        add( "arquivo", "recebe um arquivo de outro computador", List.of( ),
             args -> FileTransfer.offered( link, config, args.from( ) == null ? "alguém" : args.from( ), String.valueOf( args.text( ) ) ) );

        // Claude Code (VS Code) of this computer, seen and answered from another one: only when allowed here
        add( "claude_tela", "mostra a janela do VS Code", List.of( ), args -> claudeAllowed( args ) ? ClaudeRemote.screenshot( ) : claudeRefused( ) );
        add( "claude_clique", "clica na janela do VS Code", List.of( ), args -> claudeAllowed( args ) ? ClaudeRemote.click( String.valueOf( args.text( ) ) ) : claudeRefused( ) );
        add( "claude_texto", "digita no VS Code", List.of( ), args -> claudeAllowed( args ) ? ClaudeRemote.type( args.text( ) ) : claudeRefused( ) );
        add( "claude_tecla", "aperta uma tecla no VS Code", List.of( ), args -> claudeAllowed( args ) ? ClaudeRemote.key( args.text( ) ) : claudeRefused( ) );

        add( "remoto_abrir", "mostra a tela deste computador", List.of( ), this::openRemote );

        add( "builds", "diz qual build quebrou", List.of( "qual build quebrou", "quais builds quebraram", "como estão os builds", "tem build quebrado" ),
             args -> link.brokenBuilds( ) );

        add( "recebidos", "abre a pasta dos arquivos recebidos",
             List.of( "abre os arquivos recebidos", "mostra os arquivos recebidos", "arquivos recebidos", "abre a pasta dos arquivos" ),
             args -> sharing.openReceived( ) );

        add( "email_novo", "diz se tem email novo",
             List.of( "tem email novo", "tenho email novo", "chegou algum email", "chegou email", "quais emails chegaram", "emails novos", "email" ),
             args -> NotifyService.mailNews( ) );

        add( "email_ler", "mostra o último email",
             List.of( "mostra o último email", "abre o último email", "lê o último email", "último email" ), args -> NotifyService.showLastMail( ) );

        add( "seguranca", "diz se alguém tentou entrar no painel",
             List.of( "alguém tentou entrar no painel", "tentaram entrar no painel", "como está a segurança", "segurança do painel" ),
             args -> link.panelSecurity( ) );

        add( "versao", "diz a minha versão", List.of( "qual é a sua versão", "qual a sua versão", "versão" ), args -> Updater.describe( ) );

        // Only asked here: whoever sees this computer cannot give themselves more
        add( "remoto_quem", "diz quem está vendo esta tela",
             List.of( "quem está vendo a minha tela", "quem está vendo a tela", "tem alguém vendo a minha tela", "quem está conectado" ), args ->
             {
                 final String now = RemoteHost.describe( );
                 return now.isEmpty( ) ? "Ninguém está vendo esta tela." : now;
             } );
        add( "remoto_so_ver", "deixa quem está vendo só olhar, sem mexer",
             List.of( "só deixa ver a tela", "não deixa mexer na tela", "não deixa mexer no computador", "só deixa olhar" ), args ->
             args.from( ) != null ? "Isso só pedindo no próprio computador."
             : RemoteHost.allowControl( false ) ? "Pronto: quem está vendo só olha, sem mexer." : "Ninguém está vendo esta tela." );
        add( "remoto_mexer", "deixa quem está vendo mexer de novo",
             List.of( "deixa mexer na tela", "pode mexer na tela", "deixa mexer no computador" ), args ->
             args.from( ) != null ? "Isso só pedindo no próprio computador."
             : RemoteHost.allowControl( true ) ? "Pronto: quem está vendo pode mexer de novo." : "Ninguém está vendo esta tela." );
        add( "remoto_arquivos_nao", "não deixa quem está vendo mexer nos arquivos",
             List.of( "não deixa mexer nos meus arquivos", "não deixa mexer nos arquivos", "bloqueia os arquivos" ), args ->
             args.from( ) != null ? "Isso só pedindo no próprio computador."
             : RemoteHost.allowFiles( false ) ? "Pronto: quem está vendo não mexe mais nos arquivos daqui." : "Ninguém está vendo esta tela." );
        add( "remoto_arquivos_sim", "deixa quem está vendo mexer nos arquivos",
             List.of( "deixa mexer nos meus arquivos", "deixa mexer nos arquivos", "libera os arquivos" ), args ->
             args.from( ) != null ? "Isso só pedindo no próprio computador."
             : RemoteHost.allowFiles( true ) ? "Pronto: quem está vendo pode pegar e pôr arquivos daqui." : "Ninguém está vendo esta tela." );

        add( "remoto_parar", "fecha a tela para quem está vendo", List.of( "para de mostrar a tela", "fecha o acesso" ), args ->
        {
            final boolean seen = RemoteHost.isBeingSeen( );
            RemoteHost.closeAll( );
            return seen ? "Pronto, fechei: ninguém mais está vendo esta tela." : "Ninguém está vendo esta tela.";
        } );

        if( Platform.isWindows( ) )
        {
            add( "avisos_desligar", "para de avisar do WhatsApp",
                 List.of( "para de avisar do whatsapp", "desliga o aviso do whatsapp", "desliga o aviso de mensagem" ), args -> announceWhatsApp( false ) );
            add( "avisos_ligar", "avisa do WhatsApp", List.of( "avisa do whatsapp", "liga o aviso do whatsapp", "liga o aviso de mensagem" ),
                 args -> announceWhatsApp( true ) );
        }

        add( "aviso", "mostra um aviso do servidor (builds)", List.of( ), args ->
        {
            sayFrom( "servidor", args.title( ) == null ? "Aviso do servidor" : args.title( ), args.text( ),
                     Companion.gestureOf( "servidor", args.mood( ) ) );
            Companion.react( args.mood( ) );
            return "Ok.";
        } );
    }

    /**
     * Programs and sites from the settings:
     * abrir.youtube=https://youtube.com
     * abrir.youtube.fala=abre o youtube|abre os vídeos
     */
    private void addOpenActions( )
    {
        for( final String key : config.keysStartingWith( "abrir." ) )
        {
            final String id = key.substring( "abrir.".length( ) );
            if( id.isEmpty( ) || id.contains( "." ) || actions.containsKey( id ) )
            {
                continue;
            }
            final String target = config.get( key, "" );
            if( target.isEmpty( ) )
            {
                continue;
            }
            final List<String> phrases = new ArrayList<>( );
            for( final String phrase : config.get( key + ".fala", "abre o " + id ).split( "\\|" ) )
            {
                if( !phrase.isBlank( ) )
                {
                    phrases.add( phrase.strip( ) );
                }
            }
            phrases.add( id );
            add( id, "abre " + id, phrases, args -> open( target, id ) );
            customOpens.put( id, id );
        }
    }

    private void add( final String id, final String label, final List<String> phrases, final Function<AssistantAction.Args, String> run )
    {
        actions.put( id, new AssistantAction( id, label, List.copyOf( phrases ), run ) );
    }

    private static String announceWhatsApp( final boolean on )
    {
        NotifyService.setWhatsAppOn( on );
        return on ? "Pronto, eu aviso quem falar com você no WhatsApp." : "Pronto, não aviso mais do WhatsApp.";
    }

    private String openAnyDesk( )
    {
        final List<String> candidates = new ArrayList<>( );
        candidates.add( config.get( "anydesk.caminho", "" ) );
        candidates.add( System.getenv( "ProgramFiles(x86)" ) + "\\AnyDesk\\AnyDesk.exe" );
        candidates.add( System.getenv( "ProgramW6432" ) + "\\AnyDesk\\AnyDesk.exe" );
        candidates.add( System.getenv( "ProgramFiles" ) + "\\AnyDesk\\AnyDesk.exe" );
        for( final String candidate : candidates )
        {
            if( candidate != null && !candidate.isEmpty( ) && !candidate.startsWith( "null" ) && new File( candidate ).isFile( ) )
            {
                return open( candidate, "o AnyDesk" );
            }
        }
        return "Não achei o AnyDesk neste computador. Coloque o caminho em anydesk.caminho.";
    }

    private static String open( final String target, final String name )
    {
        try
        {
            if( target.startsWith( "https://" ) || target.startsWith( "http://" ) )
            {
                Desktop.getDesktop( ).browse( URI.create( target ) );
            }
            else
            {
                Desktop.getDesktop( ).open( new File( target ) );
            }
            return "Abrindo " + name + ".";
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not open " + target, e );
            return "Não consegui abrir " + name + ".";
        }
    }

    private String describeCommands( )
    {
        final String where = peers.isEmpty( ) ? "em casa" : peers.get( 0 ).mainSpoken( );
        final String to = peers.isEmpty( ) ? "pro trabalho" : peers.get( 0 ).spoken( ).stream( ).filter( form -> form.startsWith( "pro " ) ).findFirst( ).orElse( where );
        final StringBuilder text = new StringBuilder( "Fale (me chame de Aizen) ou digite. Por exemplo:" );
        text.append( "\n• Seu dia: que horas são, como está o clima, o que eu tenho hoje, me lembra em 20 minutos, modo foco" );
        text.append( "\n• Arquivos: manda um arquivo " ).append( to ).append( ", manda um print pro celular, manda o último arquivo, abre os arquivos recebidos" );
        text.append( "\n• Outro computador: mostra a tela " ).append( where ).append( ", manda mensagem " ).append( to )
            .append( ", liga o computador " ).append( where ).append( ", trava o computador " ).append( where );
        text.append( "\n• Email: tem email novo, mostra o último email, responde o email, escreve um email" );
        text.append( "\n• Servidor: como está o servidor, qual build quebrou, alguém tentou entrar no painel" );
        text.append( "\n• Aqui: abre o acesso remoto, trava o computador, vem aqui, para de escutar" );
        for( final String open : customOpens.keySet( ) )
        {
            text.append( "\n• " ).append( actions.get( open ).phrases( ).get( 0 ) );
        }
        text.append( "\nE pode soltar um arquivo em cima de mim que eu mando." );
        return text.toString( );
    }

    /** Phrases that can be said (lower case, with accents), for the voice grammar. */
    Set<String> spokenPhrases( )
    {
        final Set<String> phrases = new LinkedHashSet<>( );
        for( final AssistantAction action : actions.values( ) )
        {
            for( final String phrase : action.phrases( ) )
            {
                final String cleaned = clean( phrase );
                phrases.add( cleaned );
                final boolean remote = action.id( ).equals( "ligar" ) || action.id( ).equals( "status" ) || action.id( ).equals( "anydesk" )
                                       || action.id( ).equals( "travar" ) || action.id( ).equals( "hora" );
                if( remote && cleaned.contains( " " ) )
                {
                    for( final RemotePeer peer : peers )
                    {
                        for( final String spoken : peer.spoken( ) )
                        {
                            phrases.add( cleaned + " " + spoken );
                        }
                    }
                }
            }
        }
        phrases.addAll( sharing.spokenPhrases( peers ) );
        phrases.addAll( List.of( "responde o email", "responde o último email", "escreve um email" ) );
        for( final String number : PortugueseNumbers.SPOKEN_MINUTES )
        {
            phrases.add( "me lembra em " + number + ( number.equals( "um" ) ? " minuto" : " minutos" ) );
            phrases.add( "me lembra daqui a " + number + ( number.equals( "um" ) ? " minuto" : " minutos" ) );
        }
        phrases.addAll( List.of( "me lembra em meia hora", "me lembra em uma hora", "me lembra em duas horas", "me lembra daqui a uma hora",
                                 "modo foco", "modo foco de vinte e cinco minutos", "modo foco de cinquenta minutos", "modo foco de uma hora" ) );
        for( final RemotePeer peer : peers )
        {
            for( final String spoken : peer.spoken( ) )
            {
                phrases.add( "manda mensagem " + spoken );
                phrases.add( "manda uma mensagem " + spoken );
                phrases.add( "chama " + spoken );
            }
        }
        return phrases;
    }

    // ---------------------------------------------------------------- requests from here

    /**
     * A request said or typed on this computer, such as "abre o acesso remoto",
     * "abre o acesso remoto em casa", "me lembra em 20 minutos de ligar pro cliente".
     *
     * @return the answer, or null when it was not understood
     */
    Reply request( final String text )
    {
        final String original = text == null ? "" : text.strip( );
        String request = normalize( original ).replace( "e mail", "email" );

        Reply special = parametrized( original, normalize( original ) );
        if( special == null )
        {
            special = mailRequest( original, request );
        }
        if( special == null )
        {
            special = sharing.request( request, peers );
        }
        if( special != null )
        {
            return special;
        }

        RemotePeer peer = null;
        for( final RemotePeer candidate : peers )
        {
            for( final String form : candidate.spoken( ) )
            {
                final String spoken = normalize( form );
                if( request.endsWith( " " + spoken ) )
                {
                    peer = candidate;
                    request = request.substring( 0, request.length( ) - spoken.length( ) ).strip( );
                    break;
                }
            }
            if( peer != null )
            {
                break;
            }
        }

        final AssistantAction action = find( request );
        if( action == null || action.phrases( ).isEmpty( ) )
        {
            return null;
        }
        if( peer == null )
        {
            log.log( Level.INFO, "Running \"{0}\" asked on this computer", action.id( ) );
            final String gesture = GESTURES.get( action.id( ) );
            if( action.id( ).equals( "clima" ) )
            {
                if( !weather.hasCity( ) )
                {
                    return new Reply( Weather.ASK_CITY, weather::setCity );
                }
                CompletableFuture.supplyAsync( weather::now ).thenAccept( report -> say( report.title( ), report.message( ), report.gesture( ) ) );
                return Reply.of( "" ); // the answer comes in a moment
            }
            if( SLOW.contains( action.id( ) ) )
            {
                CompletableFuture.supplyAsync( ( ) -> action.run( ).apply( AssistantAction.Args.NONE ) )
                                 .thenAccept( answer -> say( answer, null, gesture ) );
                return Reply.of( "Deixa eu ver...", "pensando" );
            }
            return Reply.of( action.run( ).apply( AssistantAction.Args.NONE ), gesture );
        }
        if( action.id( ).equals( "ligar" ) )
        {
            final RemotePeer target = peer;
            CompletableFuture.supplyAsync( ( ) -> link.wake( target.name( ) ) ).thenAccept( answer -> say( answer, null ) );
            return Reply.of( "Pedindo pro servidor ligar o computador " + peer.name( ) + "...", "ligar-pc" );
        }
        return Reply.of( sendToPeer( peer, action.id( ), null ), "megafone" );
    }

    /** "responde o email: obrigado", "escreve um email para ana@exemplo.com: oi". */
    private static Reply mailRequest( final String original, final String request )
    {
        final int colon = original.indexOf( ':' );
        final String text = colon < 0 ? "" : original.substring( colon + 1 ).strip( );
        final String asked = colon < 0 ? request : normalize( original.substring( 0, colon ) ).replace( "e mail", "email" );
        if( asked.matches( "(?:responde|responda|responder)(?: (?:a )?(?:o|esse|este|ao))?(?: ultimo)? email" ) )
        {
            return text.isEmpty( ) ? new Reply( "O que eu respondo?", Assistant::answerMail ) : Reply.of( answerMail( text ) );
        }
        if( asked.matches( "(?:escreve|escreva|escrever|manda|mandar|novo)(?: um)?(?: novo)? email(?: .*)?" ) )
        {
            final Matcher address = Pattern.compile( "[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+" ).matcher( original );
            return Reply.of( NotifyService.writeMail( address.find( ) ? address.group( ) : "", text ) );
        }
        return null;
    }

    private static String answerMail( final String text )
    {
        CompletableFuture.supplyAsync( ( ) -> NotifyService.answerMail( text.strip( ) ) ).thenAccept( answer -> say( answer, null ) );
        return "Abrindo a resposta...";
    }

    /** Requests with a value in them: reminders, focus mode, messages. */
    private Reply parametrized( final String original, final String request )
    {
        Matcher matcher = REMIND_IN.matcher( request );
        if( matcher.matches( ) )
        {
            double amount = PortugueseNumbers.parse( matcher.group( 1 ) );
            if( amount <= 0 )
            {
                return Reply.of( "Não entendi em quanto tempo." );
            }
            final boolean hours = matcher.group( 2 ).startsWith( "h" );
            double seconds = amount * ( hours ? 3600 : 60 );
            if( matcher.group( 3 ) != null )
            {
                final String more = matcher.group( 3 );
                final double minutes = more.equals( "meia" ) ? 30 : PortugueseNumbers.parse( more.replaceAll( " ?(minutos|minuto|mins|min)$", "" ) );
                if( minutes <= 0 )
                {
                    return Reply.of( "Não entendi em quanto tempo." );
                }
                seconds += minutes * 60;
            }
            final LocalDateTime when = LocalDateTime.now( ).plusSeconds( Math.round( seconds ) );
            return remind( when, tail( original, request, matcher.start( 4 ) ) );
        }
        matcher = REMIND_AT.matcher( request );
        if( matcher.matches( ) )
        {
            int hour = Integer.parseInt( matcher.group( 1 ) );
            final int minute = matcher.group( 2 ) == null ? 0 : Integer.parseInt( matcher.group( 2 ) );
            final String period = matcher.group( 3 );
            if( hour > 23 || minute > 59 || period != null && hour > 12 )
            {
                return Reply.of( "Esse horário não existe." );
            }
            if( period != null )
            {
                // "12 da noite" is midnight, "12 da tarde" is noon, "5 da tarde" is 17:00
                hour = hour % 12 + ( period.equals( "tarde" ) || period.equals( "noite" ) ? 12 : 0 );
                if( hour == 12 && period.equals( "noite" ) )
                {
                    hour = 0;
                }
            }
            final LocalDateTime now = LocalDateTime.now( );
            LocalDateTime when = LocalDate.now( ).atTime( hour, minute );
            if( period == null && hour >= 1 && hour <= 11 && when.isBefore( now ) && when.plusHours( 12 ).isAfter( now ) )
            {
                when = when.plusHours( 12 ); // "as 3", said at 14:00, is 15:00
            }
            if( when.isBefore( now ) )
            {
                when = when.plusDays( 1 );
            }
            return remind( when, tail( original, request, matcher.start( 4 ) ) );
        }
        matcher = FOCUS.matcher( request );
        if( matcher.matches( ) )
        {
            int minutes = 50;
            if( matcher.group( 1 ) != null )
            {
                final double amount = PortugueseNumbers.parse( matcher.group( 1 ) );
                if( amount > 0 )
                {
                    minutes = (int)Math.round( amount * ( matcher.group( 2 ).startsWith( "hora" ) ? 60 : 1 ) );
                }
            }
            return Reply.of( Companion.startFocus( Math.max( 1, Math.min( 600, minutes ) ) ), "ler" );
        }
        for( final RemotePeer peer : peers )
        {
            for( final String form : peer.spoken( ) )
            {
                final String spoken = Pattern.quote( normalize( form ) );
                matcher = Pattern.compile( "^(?:manda|mande|envia|envie)(?: uma)? mensagem " + spoken + "(?: (.+))?$" ).matcher( request );
                if( matcher.matches( ) )
                {
                    final String message = tail( original, request, matcher.start( 1 ) );
                    if( message == null )
                    {
                        return new Reply( "O que eu digo " + form + "?", answer -> sendToPeer( peer, "mensagem", answer ) );
                    }
                    return Reply.of( sendToPeer( peer, "mensagem", message ), "megafone" );
                }
                if( request.matches( "^(?:chama|chame|chamar) " + spoken + "$" ) )
                {
                    return Reply.of( sendToPeer( peer, "chamar", null ), "megafone" );
                }
            }
        }
        return null;
    }

    private Reply remind( final LocalDateTime when, final String what )
    {
        if( what == null )
        {
            return new Reply( "De quê?", answer -> reminders.add( when, answer.strip( ) ) );
        }
        return Reply.of( reminders.add( when, what ), "despertador" );
    }

    /**
     * The words of the original text from where a group of the normalized request starts
     * (normalizing keeps the words, so they line up), keeping the user's own spelling;
     * a text after ":" is taken as it is.
     */
    private static String tail( final String original, final String request, final int start )
    {
        if( start < 0 )
        {
            return null;
        }
        final int colon = original.indexOf( ':' );
        if( colon >= 0 && colon + 1 < original.length( ) && !original.substring( colon + 1 ).isBlank( )
            && !original.substring( 0, colon ).matches( ".*\\d$" ) )
        {
            return original.substring( colon + 1 ).strip( );
        }
        final int skip = request.substring( 0, start ).isBlank( ) ? 0 : request.substring( 0, start ).strip( ).split( " " ).length;
        final String[] words = original.replaceAll( "[^\\p{L}0-9 ]", " " ).strip( ).split( "\\s+" );
        if( skip >= words.length )
        {
            return null;
        }
        return String.join( " ", Arrays.copyOfRange( words, skip, words.length ) );
    }

    private AssistantAction find( final String request )
    {
        if( request.isEmpty( ) )
        {
            return null;
        }
        final AssistantAction byId = actions.get( request );
        if( byId != null )
        {
            return byId;
        }
        for( final AssistantAction action : actions.values( ) )
        {
            for( final String phrase : action.phrases( ) )
            {
                if( normalize( phrase ).equals( request ) )
                {
                    return action;
                }
            }
        }
        // Typed requests can say a bit more ("abre o anydesk por favor"), but not a reminder
        // that was not understood: its text could have the words of another command
        if( request.matches( "^(?:me )?lembr.*" ) )
        {
            return null;
        }
        for( final AssistantAction action : actions.values( ) )
        {
            for( final String phrase : action.phrases( ) )
            {
                final String normalized = normalize( phrase );
                if( normalized.contains( " " ) && request.contains( normalized ) )
                {
                    return action;
                }
            }
        }
        return null;
    }

    /** Asks another computer, through the server, to run an action; its answer comes later in a bubble. */
    private String sendToPeer( final RemotePeer peer, final String actionId, final String text )
    {
        if( !link.isConfigured( ) )
        {
            return "Não estou ligado ao servidor. Clique em mim com o botão direito > Conectar ao servidor.";
        }
        log.log( Level.INFO, "Sending \"{0}\" to {1}", new Object[ ] { actionId, peer.name( ) } );
        CompletableFuture.supplyAsync( ( ) -> link.send( peer.name( ), actionId, text ) )
                         .thenAccept( reply -> say( "Computador " + peer.name( ) + ":", reply ) );
        return actionId.equals( "mensagem" ) ? "Mandando..." : "Pedindo pro computador " + peer.name( ) + "...";
    }

    // ---------------------------------------------------------------- requests from other computers

    /** A command another computer sent through the server. Only the actions in servidor.permitir run. */
    private String runFromServer( final String actionId, final AssistantAction.Args args )
    {
        final AssistantAction action = actionId == null ? null : actions.get( actionId );
        if( action == null )
        {
            return "Não conheço essa ação.";
        }
        if( !remoteAllowed.contains( action.id( ) ) )
        {
            log.log( Level.WARNING, "Command \"{0}\" from {1} refused: not in servidor.permitir", new Object[ ] { actionId, args.from( ) } );
            return "Isso eu não faço a pedido de outro computador.";
        }
        return execute( action, args, true );
    }

    private String execute( final AssistantAction action, final AssistantAction.Args args, final boolean fromElsewhere )
    {
        if( LockService.isBusy( ) && !action.id( ).equals( "status" ) )
        {
            return "Agora não: estou pedindo a senha.";
        }
        log.log( Level.INFO, "Running \"{0}\" asked by {1}", new Object[ ] { action.id( ), args.from( ) } );
        final String reply = SLOW.contains( action.id( ) ) ? action.run( ).apply( args ) : runOnSwing( action, args );
        final boolean speaksItself = Set.of( "mensagem", "chamar", "aviso", "status", "conversa", "vibrar", "arquivo", "remoto_abrir",
                "claude_tela", "claude_clique", "claude_texto", "claude_tecla" ).contains( action.id( ) );
        if( !speaksItself && fromElsewhere )
        {
            final String who = LockService.userName( ).isEmpty( ) ? "Você" : LockService.userName( );
            say( reply, who + " pediu " + ( args.from( ) == null ? "de outro computador." : "pelo computador \"" + args.from( ) + "\"." ) );
        }
        return reply;
    }

    // ---------------------------------------------------------------- requests from the API

    /** Runs a command that came through the local API (this computer, with its token). */
    public static Result runCommand( final String actionId, final JsonObject body )
    {
        final Assistant assistant = get( );
        if( assistant == null )
        {
            return new Result( 503, "O assistente não está pronto." );
        }
        final AssistantAction action = actionId == null ? null : assistant.actions.get( actionId );
        if( action == null )
        {
            return new Result( 404, "Não conheço essa ação." );
        }
        final AssistantAction.Args args = new AssistantAction.Args( string( body, "texto" ), string( body, "de" ),
                                                                    string( body, "titulo" ), string( body, "humor" ) );
        return new Result( 200, assistant.execute( action, args, args.from( ) != null ) );
    }

    private static String string( final JsonObject body, final String key )
    {
        return body != null && body.has( key ) && !body.get( key ).isJsonNull( ) ? body.get( key ).getAsString( ) : null;
    }

    private static String runOnSwing( final AssistantAction action, final AssistantAction.Args args )
    {
        if( SwingUtilities.isEventDispatchThread( ) )
        {
            return action.run( ).apply( args );
        }
        final AtomicReference<String> reply = new AtomicReference<>( "" );
        try
        {
            SwingUtilities.invokeAndWait( ( ) -> reply.set( action.run( ).apply( args ) ) );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
        }
        catch( final java.lang.reflect.InvocationTargetException e )
        {
            log.log( Level.WARNING, "Action " + action.id( ) + " failed", e.getCause( ) );
            return "Deu erro ao fazer isso.";
        }
        return reply.get( );
    }

    // ---------------------------------------------------------------- typed requests

    // ---------------------------------------------------------------- remote access

    /** Somebody wants to see this computer: only when it is switched on here, and it is always said. */
    private String openRemote( final AssistantAction.Args args )
    {
        if( !ClaudeRemote.isSupported( ) || !config.getBoolean( "remoto.permitir", false ) )
        {
            return "Esse computador não deixa acessar. Lá: botão direito no Aizen > Assistente > Deixar acessar este computador.";
        }
        if( args.text( ) == null || !args.text( ).matches( "[0-9a-f]{48}" ) )
        {
            return "Pedido inválido.";
        }
        final String who = RemoteHost.who( args.from( ) );
        try
        {
            link.openRemote( args.text( ), args.from( ), ( ) -> say( who + " não está mais vendo esta tela.", null ) );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Remote access not opened", e );
            return "O computador não conseguiu abrir a conexão.";
        }
        // In the balloon, with buttons: whoever is here decides at once; nobody here, all stays as it is
        com.group_finity.mascot.notify.QuestionBubble.ask( who + " está vendo e controlando esta tela.",
                                                          List.of( "Tudo bem", "Só deixar ver", "Desconectar" ), 40 ).thenAccept( answer ->
        {
            if( answer == 1 )
            {
                RemoteHost.allowControl( false );
                say( "Pronto: " + who.replaceFirst( "^O ", "o " ) + " só vê, sem mexer.", "Para deixar mexer de novo, diga: deixa mexer na tela." );
            }
            else if( answer == 2 )
            {
                RemoteHost.closeAll( );
            }
        } );
        return "ok";
    }

    /** His games with the mouse arrow ("BrincarSeta") and with the windows ("Throwing"). */
    static boolean isPlaying( final Mascot mascot, final String setting )
    {
        return Main.getInstance( ).getMascotBooleanSetting( setting, mascot );
    }

    static void setPlaying( final Mascot mascot, final String setting, final boolean on )
    {
        if( setting.equals( CursorPlay.SETTING ) )
        {
            CursorPlay.setOn( mascot, on );
        }
        else
        {
            Main.getInstance( ).setMascotBooleanSetting( setting, mascot, on );
        }
    }

    private static String playSetting( final String setting, final boolean on )
    {
        final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
        if( mascot == null )
        {
            return "Agora não consigo.";
        }
        setPlaying( mascot, setting, on );
        final boolean arrow = setting.equals( CursorPlay.SETTING );
        return on ? ( arrow ? "Oba! Quando a seta ficar parada um tempo, eu vou buscar." : "Pode deixar: vou empurrar as janelas de vez em quando." )
                  : ( arrow ? "Tá bom, não mexo mais na seta." : "Tá bom, não empurro mais as janelas." );
    }

    static boolean isRemoteAllowed( )
    {
        final Assistant assistant = get( );
        return assistant != null && assistant.config.getBoolean( "remoto.permitir", false );
    }

    static void setRemoteAllowed( final boolean allowed )
    {
        final Assistant assistant = get( );
        if( assistant == null )
        {
            return;
        }
        try
        {
            assistant.config.set( "remoto.permitir", String.valueOf( allowed ) );
            if( !allowed )
            {
                RemoteHost.closeAll( );
            }
            say( allowed ? "Pronto: o painel e os seus outros computadores podem ver e controlar este aqui."
                         : "Pronto: ninguém mais acessa este computador.", null );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save remoto.permitir", e );
        }
    }

    /** See and control another computer, in a window of this Aizen. */
    static void openRemoteScreen( final String computer )
    {
        final Assistant assistant = get( );
        if( assistant != null )
        {
            final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
            if( mascot != null )
            {
                mascot.gesture( "luneta", false );
            }
            RemoteViewer.open( computer, ( ) -> assistant.link.remotePage( computer ), assistant.identity( ) );
        }
    }

    // ---------------------------------------------------------------- Claude of this computer, from another one

    private long claudeAnnounced;

    /** Allowed only when switched on here (claude.remoto=true); the shimeji says who is using it. */
    private boolean claudeAllowed( final AssistantAction.Args args )
    {
        if( !ClaudeRemote.isSupported( ) || !config.getBoolean( "claude.remoto", false ) )
        {
            return false;
        }
        if( System.currentTimeMillis( ) - claudeAnnounced > 10 * 60_000L )
        {
            claudeAnnounced = System.currentTimeMillis( );
            say( "O computador \"" + ( args.from( ) == null ? "?" : args.from( ) ) + "\" está vendo o Claude daqui.",
                 "Para não deixar: botão direito > Assistente > Deixar ver o Claude daqui." );
        }
        return true;
    }

    private static String claudeRefused( )
    {
        return "Esse computador não deixa ver o Claude. Lá: botão direito > Assistente > Deixar ver o Claude daqui.";
    }

    static boolean isClaudeShared( )
    {
        final Assistant assistant = get( );
        return assistant != null && assistant.config.getBoolean( "claude.remoto", false );
    }

    static void setClaudeShared( final boolean shared )
    {
        final Assistant assistant = get( );
        if( assistant == null )
        {
            return;
        }
        try
        {
            assistant.config.set( "claude.remoto", String.valueOf( shared ) );
            say( shared ? "Pronto: os seus outros computadores podem ver e responder o Claude (VS Code) daqui."
                        : "Pronto: ninguém mais vê o Claude daqui.", null );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save claude.remoto", e );
        }
    }

    /** Menu: the chat window with another computer. */
    static void openConversation( final String computer )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant != null )
            {
                ConversationWindow.open( computer, ( action, text ) -> assistant.link.send( computer, action, text ), true );
            }
        } );
    }

    /** Menu: send files to another computer, or to the panel (FileTransfer.PANEL). */
    static void chooseFiles( final String computer )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant != null )
            {
                FileTransfer.choose( assistant.link, computer );
            }
        } );
    }

    /** Files dropped in a conversation. Swing thread. */
    static void sendFiles( final String computer, final List<File> files, final java.util.function.Consumer<String> tell )
    {
        final Assistant assistant = get( );
        if( assistant != null )
        {
            FileTransfer.send( assistant.link, computer, files, tell );
        }
    }

    /** Files copied here, to be pasted on another computer. Any thread. */
    static void sendCopied( final String computer, final List<File> files, final java.util.function.BiConsumer<List<String>, String> done )
    {
        final Assistant assistant = get( );
        if( assistant != null )
        {
            FileTransfer.sendCopied( assistant.link, computer, files, true, done );
        }
    }

    static boolean hasServer( )
    {
        final Assistant assistant = get( );
        return assistant != null && assistant.link.isConfigured( );
    }

    /** Menu: shake the other computer's Aizen. */
    static void nudge( final String computer )
    {
        final Assistant assistant = get( );
        if( assistant != null )
        {
            CompletableFuture.supplyAsync( ( ) -> assistant.link.send( computer, "vibrar", null ) ).thenAccept( reply ->
            {
                if( !"ok".equals( reply ) )
                {
                    say( "Computador " + computer + ":", reply );
                }
            } );
        }
    }

    /** Menu: the window with the other computer's Claude (VS Code). */
    static void openClaude( final String computer )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant != null )
            {
                ClaudeViewer.show( assistant.link, computer );
            }
        } );
    }

    // ---------------------------------------------------------------- right-click menu

    /** A request from the "Assistente" menu: the same as saying it; the answer comes in a bubble. */
    static void runFromMenu( final String text )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant == null || LockService.isBusy( ) )
            {
                return;
            }
            final Reply reply = assistant.request( text );
            if( reply == null )
            {
                say( "Não consegui fazer isso.", null, "nao-entendi" );
            }
            else if( reply.options( ) != null || reply.followUp( ) != null )
            {
                assistant.present( reply );
            }
            else if( !reply.text( ).isEmpty( ) )
            {
                say( reply.text( ), null, reply.gesture( ) );
            }
        } );
    }

    /** "Clima" in the right-click menu. */
    public static void tellWeather( )
    {
        runFromMenu( "clima" );
    }

    /** Asks the city of the weather in the bubble. Swing thread. @return false if the bubble is being used */
    static boolean askWeatherCity( )
    {
        final Assistant assistant = get( );
        if( assistant == null || assistant.chat != null || LockService.isBusy( ) )
        {
            return false;
        }
        // Without taking the keyboard: whoever is typing goes on, and answers with a click
        assistant.openChat( null, false, false );
        if( assistant.chat == null )
        {
            return false;
        }
        assistant.answerTyped( Reply.choose( "Quer que eu fale o clima três vezes por dia? Só preciso saber a cidade.",
                                             List.of( "Dizer a cidade", "Agora não" ),
                                             choice -> choice == 0 ? new Reply( Weather.ASK_CITY, assistant.weather::setCity )
                                                                   : Reply.of( "Tudo bem. Quando quiser, é só pedir \"clima\"." ) ) );
        return true;
    }

    /** The menu's "Trocar a cidade do clima": asks it now, with the keyboard. */
    static void askWeatherCityNow( )
    {
        final Assistant assistant = get( );
        if( assistant == null || LockService.isBusy( ) )
        {
            return;
        }
        if( assistant.chat == null )
        {
            assistant.openChat( null, false );
        }
        if( assistant.chat != null )
        {
            assistant.answerTyped( new Reply( Weather.ASK_CITY, assistant.weather::setCity ) );
        }
    }

    /** A menu item that needs a text (a message, a reminder): the bubble asks it first. */
    static void askFromMenu( final Mascot mascot, final String question, final String prefix )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant == null || assistant.chat != null || LockService.isBusy( ) )
            {
                return;
            }
            assistant.openChat( mascot, false );
            if( assistant.chat == null )
            {
                return;
            }
            assistant.chat.setOnCancel( assistant::closeChat );
            assistant.chat.ask( question, false, "", answer ->
                    assistant.answerTyped( answer.isBlank( ) ? null : assistant.request( prefix + answer.strip( ) ) ) );
        } );
    }

    /** The other computers connected to the server right now. */
    static List<RemotePeer> currentPeers( )
    {
        final Assistant assistant = get( );
        return assistant == null ? List.of( ) : assistant.peers;
    }

    static Map<String, String> customOpens( )
    {
        final Assistant assistant = get( );
        return assistant == null ? Map.of( ) : assistant.customOpens;
    }

    /** Opens the shimeji's speech bubble to type a request (right-click menu). */
    public static void askTyped( final Mascot mascot )
    {
        SwingUtilities.invokeLater( ( ) ->
        {
            final Assistant assistant = get( );
            if( assistant != null && assistant.chat == null && !LockService.isBusy( ) )
            {
                assistant.openChat( mascot, true );
            }
        } );
    }

    /** @param askRequest ask "O que você quer?" right away */
    private void openChat( final Mascot preferred, final boolean askRequest )
    {
        openChat( preferred, askRequest, true );
    }

    private void openChat( final Mascot preferred, final boolean askRequest, final boolean focus )
    {
        Mascot mascot = preferred;
        if( mascot == null || mascot.isAway( ) || mascot.getScreenBounds( ) == null )
        {
            mascot = com.group_finity.mascot.notify.Messenger.find( );
        }
        if( mascot == null )
        {
            return;
        }
        final Mascot talking = mascot;
        talking.setTalking( true );
        talking.gesture( "ouvindo", false );
        chatMascot = talking;
        chat = new ChatWindow( ( ) -> com.group_finity.mascot.notify.Messenger.where( talking ) );
        chat.setOnCancel( this::closeChat );
        if( focus )
        {
            chat.open( );
        }
        else
        {
            chat.openWithoutFocus( );
        }
        if( !askRequest )
        {
            return;
        }
        chat.ask( "O que você quer?", false, "", answer -> answerTyped( answer.isBlank( ) ? null : request( answer ) ) );
    }

    /** Asks something with buttons or a field, in the bubble that is open or in a new one. */
    private void present( final Reply reply )
    {
        if( chat == null )
        {
            openChat( null, false );
        }
        if( chat == null )
        {
            say( reply.text( ), null ); // no shimeji on the screen to ask
            return;
        }
        answerTyped( reply );
    }

    /** Files dropped on a shimeji: it asks to whom they go. Swing thread. */
    public static void filesDropped( final Mascot mascot, final List<File> files )
    {
        final Assistant assistant = get( );
        if( assistant == null || files.isEmpty( ) || assistant.chat != null || LockService.isBusy( ) )
        {
            return;
        }
        assistant.openChat( mascot, false );
        if( assistant.chat != null )
        {
            assistant.answerTyped( Sharing.dropped( files, assistant.peers ) );
        }
    }

    private void answerTyped( final Reply reply )
    {
        if( chat == null )
        {
            return;
        }
        if( chatMascot != null )
        {
            chatMascot.gesture( reply == null ? "nao-entendi" : reply.gesture( ) == null ? "falando" : reply.gesture( ), false );
        }
        if( reply != null && reply.options( ) != null )
        {
            final int seq = ++promptSeq;
            final ChatWindow asked = chat;
            chat.choose( reply.text( ), reply.options( ), choice ->
            {
                if( chat == asked && promptSeq == seq )
                {
                    promptSeq++;
                    answerTyped( reply.choice( ).apply( choice ) );
                }
            } );
            final Timer noAnswer = new Timer( 60_000, e ->
            {
                if( chat == asked && promptSeq == seq )
                {
                    closeChat( ); // nobody is here: the shimeji walks again
                }
            } );
            noAnswer.setRepeats( false );
            noAnswer.start( );
            return;
        }
        if( reply != null && reply.followUp( ) != null )
        {
            final int seq = ++promptSeq;
            final ChatWindow asked = chat;
            chat.allowKeyboard( );
            chat.ask( reply.text( ), false, "", answer ->
            {
                if( chat == asked && promptSeq == seq )
                {
                    promptSeq++;
                    answerTyped( Reply.of( reply.followUp( ).apply( answer ) ) );
                }
            } );
            final Timer noAnswer = new Timer( 60_000, e ->
            {
                if( chat == asked && promptSeq == seq )
                {
                    closeChat( ); // nobody is here: the shimeji walks again
                }
            } );
            noAnswer.setRepeats( false );
            noAnswer.start( );
            return;
        }
        final String text = reply == null ? "Não sei fazer isso. Digite \"ajuda\" para ver o que eu sei."
                            : reply.text( ).isEmpty( ) ? "Ok!" : reply.text( );
        chat.say( text );
        closeChatLater( text.contains( "\n" ) ? 10000 : 3000 );
    }

    private void closeChatLater( final int millis )
    {
        final ChatWindow mine = chat;
        final Timer timer = new Timer( millis, e ->
        {
            if( chat == mine )
            {
                closeChat( );
            }
        } );
        timer.setRepeats( false );
        timer.start( );
    }

    void closeChat( )
    {
        if( chat != null )
        {
            chat.dispose( );
            chat = null;
        }
        if( chatMascot != null )
        {
            chatMascot.setTalking( false );
            chatMascot = null;
        }
    }

    // ---------------------------------------------------------------- voice

    public static boolean isVoiceSupported( )
    {
        return VoiceService.isSupported( );
    }

    public static boolean isVoiceEnabled( )
    {
        return Boolean.parseBoolean( Main.getInstance( ).getProperties( ).getProperty( VOICE_SETTING, "false" ) );
    }

    /** Switches the microphone on or off, and remembers it. */
    public static void setVoiceEnabled( final boolean enabled )
    {
        final Assistant assistant = get( );
        if( assistant == null )
        {
            return;
        }
        assistant.rememberVoice( enabled );
        if( enabled )
        {
            assistant.startVoice( true, true );
        }
        else
        {
            assistant.stopVoice( );
        }
    }

    private synchronized void startVoice( final boolean announce, final boolean complain )
    {
        if( voice != null )
        {
            return;
        }
        voice = new VoiceService( this, config, announce, complain );
        voice.start( );
    }

    private synchronized void stopVoice( )
    {
        if( voice != null )
        {
            voice.stop( );
            voice = null;
        }
    }

    /** Called by the voice service with what was said after the wake word. */
    void heard( final String text )
    {
        if( LockService.isBusy( ) )
        {
            return;
        }
        SwingUtilities.invokeLater( ( ) ->
        {
            if( text.isEmpty( ) )
            {
                say( "Oi! Tô ouvindo.", "Diga \"Aizen, ajuda\" para ver o que eu sei fazer.", "ouvindo" );
                return;
            }
            final Reply reply = request( text );
            if( reply == null )
            {
                say( "Não entendi.", "Você disse: " + text, "nao-entendi" );
            }
            else if( reply.options( ) != null )
            {
                present( reply );
            }
            else if( reply.followUp( ) != null )
            {
                say( reply.text( ), "Pode falar.", "ouvindo" );
                final VoiceService listening = voice;
                if( listening != null )
                {
                    listening.dictate( answer -> SwingUtilities.invokeLater( ( ) ->
                    {
                        if( answer == null || answer.isBlank( ) )
                        {
                            say( "Não ouvi nada.", "Tente de novo.", "nao-entendi" );
                        }
                        else
                        {
                            say( reply.followUp( ).apply( answer ), "Você disse: " + answer );
                        }
                    } ) );
                }
            }
            else if( !reply.text( ).isEmpty( ) )
            {
                say( reply.text( ), "Você disse: " + text, reply.gesture( ) );
            }
        } );
    }

    // ---------------------------------------------------------------- speaking

    /** The shimeji says something in its speech bubble. */
    static void say( final String title, final String message )
    {
        sayFrom( "assistente", title, message );
    }

    /** @param gesture what it does while it says it ("email"); null = only talks; "" = goes on with what it was doing */
    static void say( final String title, final String message, final String gesture )
    {
        sayFrom( "assistente", title, message, gesture );
    }

    static void sayFrom( final String source, final String title, final String message )
    {
        sayFrom( source, title, message, null );
    }

    /** @param source "assistente", "lembrete" and "mensagem" go through focus mode; others wait */
    static void sayFrom( final String source, final String title, final String message, final String gesture )
    {
        if( title == null || title.isEmpty( ) )
        {
            return;
        }
        final NotificationCenter center = NotifyService.center( );
        if( center != null )
        {
            final int length = title.length( ) + ( message == null ? 0 : message.length( ) );
            center.post( new Notification( source, title, message, null, Math.max( 6, Math.min( 25, length / 10 ) ), gesture ) );
        }
        else
        {
            log.log( Level.INFO, "Assistant: {0} {1}", new Object[ ] { title, message } );
        }
    }

    // ---------------------------------------------------------------- text

    /** Lower case, without punctuation, single spaces, but with the accents (the voice model needs them). */
    static String clean( final String text )
    {
        return text == null ? "" : text.toLowerCase( Locale.ROOT ).replaceAll( "[^\\p{L}0-9 ]", " " ).replaceAll( "\\s+", " " ).strip( );
    }

    /** Lower case, no accents, no punctuation, single spaces: how phrases are compared. */
    static String normalize( final String text )
    {
        if( text == null )
        {
            return "";
        }
        final String noAccents = Normalizer.normalize( text.toLowerCase( Locale.ROOT ), Normalizer.Form.NFD ).replaceAll( "\\p{M}", "" );
        return noAccents.replaceAll( "[^a-z0-9 ]", " " ).replaceAll( "\\s+", " " ).strip( );
    }
}
