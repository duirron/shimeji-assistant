package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;

import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.group_finity.mascot.notify.NotifyConfig;
import com.sun.jna.Function;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Platform;

/**
 * Listens to the microphone for short spoken commands, such as "Aizen, que horas são?".
 *
 * Speech is recognized on this computer by Vosk (https://alphacephei.com/vosk), with a small
 * Portuguese model that is downloaded once to ~/.shimeji-notify/voz. No sound ever leaves
 * the computer. To be reliable with few false alarms, the recognizer only knows the phrases
 * of the assistant's commands, each preceded by the wake word.
 */
final class VoiceService
{
    private static final Logger log = Logger.getLogger( VoiceService.class.getName( ) );

    private static final String MODEL_NAME = "vosk-model-small-pt-0.3";
    private static final String MODEL_URL = "https://alphacephei.com/vosk/models/" + MODEL_NAME + ".zip";
    /** SHA-256 of MODEL_URL, checked after downloading it. */
    private static final String MODEL_SHA256 = "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7";
    private static final long MAX_MODEL_BYTES = 200L * 1024 * 1024;

    private static final float SAMPLE_RATE = 16_000f;

    private final Assistant assistant;
    private final NotifyConfig config;
    private final boolean announce;
    /** Says it when there is no microphone: only right after the user switched it on. */
    private final boolean complain;
    private final String wakeWord;
    private final double minConfidence;

    private volatile boolean running;
    private volatile TargetDataLine line;
    private Thread thread;

    /** Waiting for free speech (a message, a reminder): who gets it, and until when. */
    private volatile java.util.function.Consumer<String> dictation;
    private volatile long dictationUntil;
    private static final long DICTATION_MILLIS = 15_000;

    VoiceService( final Assistant assistant, final NotifyConfig config, final boolean announce, final boolean complain )
    {
        this.assistant = assistant;
        this.config = config;
        this.announce = announce;
        this.complain = complain;
        this.wakeWord = Assistant.clean( config.get( "voz.nome", "ai zen" ) );
        double confidence = 0.75;
        try
        {
            confidence = Double.parseDouble( config.get( "voz.confianca", "0.75" ) );
        }
        catch( final NumberFormatException e )
        {
            log.warning( "voz.confianca is not a number, using 0.75" );
        }
        this.minConfidence = confidence;
    }

    /** Vosk ships its native library for 64-bit Windows, Linux and macOS. */
    static boolean isSupported( )
    {
        return Platform.is64Bit( ) && ( Platform.isWindows( ) || Platform.isLinux( ) || Platform.isMac( ) );
    }

    void start( )
    {
        running = true;
        thread = new Thread( this::listen, "Shimeji voice commands" );
        thread.setDaemon( true );
        thread.start( );
    }

    /**
     * The next sentence is free speech, not a command: it goes to then (null if nothing
     * was said within 15 seconds).
     */
    void dictate( final java.util.function.Consumer<String> then )
    {
        dictationUntil = System.currentTimeMillis( ) + DICTATION_MILLIS;
        dictation = then;
    }

    void stop( )
    {
        running = false;
        final TargetDataLine current = line;
        if( current != null )
        {
            current.stop( );
            current.close( );
        }
    }

    // ---------------------------------------------------------------- listening

    private void listen( )
    {
        if( !isSupported( ) )
        {
            Assistant.say( "Não consigo escutar neste computador.", "Os comandos de voz precisam de Windows, Linux ou macOS de 64 bits." );
            return;
        }

        final Path modelDir;
        try
        {
            modelDir = modelDirectory( );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.SEVERE, "Voice model not available", e );
            Assistant.say( "Não consegui baixar meu ouvido.", "Veja a internet e tente ligar os comandos de voz de novo." );
            return;
        }
        if( !running )
        {
            return;
        }

        LibVosk.setLogLevel( LogLevel.WARNINGS );
        try( Model model = new Model( modelDir.toString( ) ) )
        {
            final String grammar = grammar( model );
            try( Recognizer recognizer = new Recognizer( model, SAMPLE_RATE, grammar );
                 Recognizer free = new Recognizer( model, SAMPLE_RATE ) )
            {
                recognizer.setWords( true );
                listen( recognizer, free );
            }
        }
        catch( final IOException | RuntimeException | LinkageError e )
        {
            log.log( Level.SEVERE, "Voice commands stopped", e );
            Assistant.say( "Meu ouvido deu erro.", "Os comandos de voz pararam. Veja o ShimejieeLog0.log." );
        }
    }

    private void listen( final Recognizer recognizer, final Recognizer free )
    {
        final AudioFormat format = new AudioFormat( SAMPLE_RATE, 16, 1, true, false );
        try
        {
            line = AudioSystem.getTargetDataLine( format );
            line.open( format, 8000 );
            line.start( );
        }
        catch( final LineUnavailableException | IllegalArgumentException | SecurityException e )
        {
            log.log( Level.WARNING, "Microphone not available", e );
            if( !complain )
            {
                return;
            }
            Assistant.say( "Não consegui abrir o microfone.",
                           "Veja em Configurações > Privacidade > Microfone se os apps da área de trabalho podem usar o microfone." );
            return;
        }

        log.log( Level.INFO, "Listening to the microphone (wake word \"{0}\")", wakeWord );
        if( announce )
        {
            Assistant.say( "Tô ouvindo!", "Me chame pelo nome. Por exemplo: \"Aizen, que horas são?\"", "ouvindo" );
        }

        final byte[ ] buffer = new byte[ 4096 ];
        final SilenceGate gate = new SilenceGate( );
        try
        {
            while( running )
            {
                final int got = line.read( buffer, 0, buffer.length );
                // Silence is not given to the recognizer: most of its work (4% of a core) was on nothing
                final byte[ ] sound = gate.pass( buffer, got );
                final int read = sound.length;
                final java.util.function.Consumer<String> waiting = dictation;
                if( waiting != null )
                {
                    // Free speech: the whole vocabulary, no wake word
                    if( System.currentTimeMillis( ) > dictationUntil )
                    {
                        dictation = null;
                        free.reset( );
                        waiting.accept( null );
                    }
                    else if( read > 0 && free.acceptWaveForm( sound, read ) )
                    {
                        final String said = text( free.getResult( ) );
                        if( !said.isEmpty( ) )
                        {
                            dictation = null;
                            recognizer.reset( );
                            log.log( Level.INFO, "Dictated {0} characters", said.length( ) );
                            waiting.accept( said );
                        }
                    }
                    continue;
                }
                if( read > 0 && recognizer.acceptWaveForm( sound, read ) )
                {
                    understood( recognizer.getResult( ) );
                }
            }
        }
        finally
        {
            line.close( );
            line = null;
            log.info( "Stopped listening to the microphone" );
        }
    }

    /**
     * Lets through what may be speech: louder than the room (the level of the room is learnt
     * all the time), with the moment before it and 1.5 seconds after it, so the recognizer still
     * hears the beginning of the words and the silence that ends a sentence.
     */
    static final class SilenceGate
    {
        private static final int BEFORE = 2;
        /** 1.5 seconds of 16-bit sound at 16 kHz. */
        private static final int AFTER_BYTES = 48_000;

        private final java.util.ArrayDeque<byte[ ]> before = new java.util.ArrayDeque<>( );
        private double room = -1;
        private int openFor;

        /** @return the sound to give to the recognizer now, maybe nothing */
        byte[ ] pass( final byte[ ] buffer, final int read )
        {
            if( read <= 0 )
            {
                return new byte[ 0 ];
            }
            final byte[ ] chunk = java.util.Arrays.copyOf( buffer, read );
            final double level = level( chunk );
            if( room < 0 )
            {
                room = level;
            }
            final boolean loud = level > Math.max( room * 2.5, 150 );
            // The room's level falls at once and rises slowly: a voice does not become the room
            room = level < room ? room * 0.7 + level * 0.3 : room * 0.995 + level * 0.005;
            final boolean wasOpen = openFor > 0;
            openFor = loud ? AFTER_BYTES : openFor - read;
            if( !loud && !wasOpen )
            {
                before.addLast( chunk );
                if( before.size( ) > BEFORE )
                {
                    before.removeFirst( );
                }
                return new byte[ 0 ];
            }
            if( before.isEmpty( ) )
            {
                return chunk;
            }
            final java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream( );
            before.forEach( one -> all.write( one, 0, one.length ) );
            before.clear( );
            all.write( chunk, 0, chunk.length );
            return all.toByteArray( );
        }

        /** Root mean square of 16-bit little-endian samples. */
        private static double level( final byte[ ] chunk )
        {
            double sum = 0;
            final int samples = chunk.length / 2;
            for( int i = 0; i < samples; i++ )
            {
                final int sample = (short)( ( chunk[ 2 * i ] & 0xFF ) | ( chunk[ 2 * i + 1 ] << 8 ) );
                sum += (double)sample * sample;
            }
            return samples == 0 ? 0 : Math.sqrt( sum / samples );
        }
    }

    private static String text( final String json )
    {
        final JsonObject result = JsonParser.parseString( json ).getAsJsonObject( );
        return result.has( "text" ) ? result.get( "text" ).getAsString( ).strip( ) : "";
    }

    /** A sentence was heard: run it if it is a command said with the wake word. */
    private void understood( final String json )
    {
        final JsonObject result = JsonParser.parseString( json ).getAsJsonObject( );
        final String text = result.has( "text" ) ? result.get( "text" ).getAsString( ).strip( ) : "";
        if( text.isEmpty( ) || text.contains( "[unk]" ) )
        {
            return;
        }

        double total = 0;
        int count = 0;
        final JsonElement words = result.get( "result" );
        if( words != null && words.isJsonArray( ) )
        {
            for( final JsonElement word : ( JsonArray ) words )
            {
                total += word.getAsJsonObject( ).get( "conf" ).getAsDouble( );
                count++;
            }
        }
        final double confidence = count == 0 ? 0 : total / count;
        if( confidence < minConfidence )
        {
            log.log( Level.FINE, "Ignored \"{0}\" (confidence {1})", new Object[ ] { text, confidence } );
            return;
        }

        final String request;
        if( wakeWord.isEmpty( ) )
        {
            request = text;
        }
        else if( text.equals( wakeWord ) || text.startsWith( wakeWord + " " ) )
        {
            request = text.substring( wakeWord.length( ) ).strip( );
        }
        else
        {
            return;
        }
        log.log( Level.INFO, "Heard \"{0}\" (confidence {1})", new Object[ ] { text, String.format( "%.2f", confidence ) } );
        assistant.heard( request );
    }

    /**
     * The phrases the recognizer may hear: every command preceded by the wake word.
     * Phrases with words the model does not know (such as "anydesk") are left out.
     */
    private String grammar( final Model model )
    {
        final Function findWord = NativeLibrary.getInstance( "libvosk" ).getFunction( "vosk_model_find_word" );
        final JsonArray grammar = new JsonArray( );
        final List<String> skipped = new ArrayList<>( );

        final List<String> phrases = new ArrayList<>( );
        if( !wakeWord.isEmpty( ) )
        {
            phrases.add( wakeWord );
        }
        for( final String phrase : assistant.spokenPhrases( ) )
        {
            // Without a wake word, single words would be heard all the time
            if( wakeWord.isEmpty( ) && !phrase.contains( " " ) )
            {
                continue;
            }
            phrases.add( wakeWord.isEmpty( ) ? phrase : wakeWord + " " + phrase );
        }

        for( final String phrase : phrases )
        {
            boolean known = true;
            for( final String word : phrase.split( " " ) )
            {
                if( findWord.invokeInt( new Object[ ] { model.getPointer( ), word } ) < 0 )
                {
                    known = false;
                    skipped.add( word );
                    break;
                }
            }
            if( known )
            {
                grammar.add( phrase );
            }
        }
        grammar.add( "[unk]" );
        log.log( Level.INFO, "Voice commands: {0} phrases; words the model does not know: {1}",
                 new Object[ ] { grammar.size( ) - 1, skipped.stream( ).distinct( ).toList( ) } );
        return grammar.toString( );
    }

    // ---------------------------------------------------------------- model

    /** The folder of the speech model, downloaded the first time. */
    private Path modelDirectory( ) throws IOException
    {
        final String configured = config.get( "voz.modelo", "" );
        if( !configured.isEmpty( ) )
        {
            return Path.of( configured );
        }

        final Path base = config.getDir( ).resolve( "voz" );
        final Path model = base.resolve( MODEL_NAME );
        if( Files.isRegularFile( model.resolve( "final.mdl" ) ) )
        {
            return model;
        }

        Assistant.say( "Vou baixar meu ouvido.", "São uns 32 MB, só desta vez. Depois eu escuto sem internet." );
        log.log( Level.INFO, "Downloading the voice model from {0}", MODEL_URL );
        Files.createDirectories( base );
        final Path zip = Files.createTempFile( base, "model", ".zip" );
        try
        {
            download( zip );
            unzip( zip, base );
        }
        finally
        {
            Files.deleteIfExists( zip );
        }
        if( !Files.isRegularFile( model.resolve( "final.mdl" ) ) )
        {
            throw new IOException( "The downloaded voice model has no final.mdl" );
        }
        return model;
    }

    private static void download( final Path target ) throws IOException
    {
        final HttpClient http = HttpClient.newBuilder( )
                .followRedirects( HttpClient.Redirect.NORMAL )
                .connectTimeout( Duration.ofSeconds( 20 ) )
                .build( );
        final HttpRequest request = HttpRequest.newBuilder( URI.create( MODEL_URL ) ).timeout( Duration.ofMinutes( 10 ) ).GET( ).build( );
        try
        {
            final HttpResponse<InputStream> response = http.send( request, HttpResponse.BodyHandlers.ofInputStream( ) );
            if( response.statusCode( ) != 200 )
            {
                throw new IOException( "HTTP " + response.statusCode( ) + " downloading " + MODEL_URL );
            }
            final MessageDigest sha256 = MessageDigest.getInstance( "SHA-256" );
            try( InputStream in = new DigestInputStream( response.body( ), sha256 ) )
            {
                final long size = Files.copy( in, target, StandardCopyOption.REPLACE_EXISTING );
                if( size > MAX_MODEL_BYTES )
                {
                    throw new IOException( "Voice model too large: " + size + " bytes" );
                }
            }
            final String hash = HexFormat.of( ).formatHex( sha256.digest( ) );
            if( !MODEL_SHA256.equals( hash ) )
            {
                throw new IOException( "The voice model download is not the expected file (SHA-256 " + hash + ")" );
            }
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            throw new IOException( "Download interrupted", e );
        }
        catch( final NoSuchAlgorithmException e )
        {
            throw new IOException( e );
        }
    }

    private static void unzip( final Path zip, final Path target ) throws IOException
    {
        final Path root = target.toAbsolutePath( ).normalize( );
        try( ZipInputStream in = new ZipInputStream( Files.newInputStream( zip ) ) )
        {
            ZipEntry entry;
            while( ( entry = in.getNextEntry( ) ) != null )
            {
                final Path out = root.resolve( entry.getName( ) ).normalize( );
                if( !out.startsWith( root ) )
                {
                    throw new IOException( "Bad path in the voice model: " + entry.getName( ) );
                }
                if( entry.isDirectory( ) )
                {
                    Files.createDirectories( out );
                }
                else
                {
                    Files.createDirectories( out.getParent( ) );
                    Files.copy( in, out, StandardCopyOption.REPLACE_EXISTING );
                }
            }
        }
    }
}
