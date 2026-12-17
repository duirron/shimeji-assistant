package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.group_finity.mascot.lock.LockService;
import com.group_finity.mascot.notify.NotifyConfig;
import com.sun.jna.Platform;

/**
 * The weather, from Open-Meteo (https://open-meteo.com: free, no key). The shimeji tells it when
 * it opens and at the times in clima.horarios, waiting for somebody to be at the computer, and
 * whenever it is asked. Only the city (its name once, then its coordinates) is sent.
 */
final class Weather
{
    private static final Logger log = Logger.getLogger( Weather.class.getName( ) );
    private static final HttpClient HTTP = HttpClient.newBuilder( ).connectTimeout( Duration.ofSeconds( 10 ) ).build( );

    /** A time that passed with nobody here is still told up to this long after. */
    private static final Duration STILL_USEFUL = Duration.ofHours( 3 );
    private static final int MAX_TRIES = 5;

    static final String ASK_CITY = "De qual cidade eu falo o clima?\n(ex.: Campinas, SP)";

    private static final Map<String, String> STATES = Map.ofEntries(
            Map.entry( "ac", "acre" ), Map.entry( "al", "alagoas" ), Map.entry( "ap", "amapa" ), Map.entry( "am", "amazonas" ),
            Map.entry( "ba", "bahia" ), Map.entry( "ce", "ceara" ), Map.entry( "df", "distrito federal" ), Map.entry( "es", "espirito santo" ),
            Map.entry( "go", "goias" ), Map.entry( "ma", "maranhao" ), Map.entry( "mt", "mato grosso" ), Map.entry( "ms", "mato grosso do sul" ),
            Map.entry( "mg", "minas gerais" ), Map.entry( "pa", "para" ), Map.entry( "pb", "paraiba" ), Map.entry( "pr", "parana" ),
            Map.entry( "pe", "pernambuco" ), Map.entry( "pi", "piaui" ), Map.entry( "rj", "rio de janeiro" ), Map.entry( "rn", "rio grande do norte" ),
            Map.entry( "rs", "rio grande do sul" ), Map.entry( "ro", "rondonia" ), Map.entry( "rr", "roraima" ), Map.entry( "sc", "santa catarina" ),
            Map.entry( "sp", "sao paulo" ), Map.entry( "se", "sergipe" ), Map.entry( "to", "tocantins" ) );

    /** What to say, and the gesture to do meanwhile. */
    record Report( String title, String message, String gesture )
    {
    }

    private final NotifyConfig config;

    /** Times up to this one were told (or had passed when it opened). */
    private LocalDateTime handled = LocalDateTime.now( );
    private boolean due;
    private boolean asked;
    private boolean busy;
    private int tries;
    private long nextTry;

    Weather( final NotifyConfig config )
    {
        this.config = config;
        due = config.getBoolean( "clima.abrir", true );
    }

    /** Swing thread. */
    void start( )
    {
        final Timer timer = new Timer( 15_000, e -> tick( ) );
        timer.setInitialDelay( 20_000 );
        timer.start( );
    }

    boolean hasCity( )
    {
        return !config.get( "clima.latitude", "" ).isEmpty( ) && !config.get( "clima.longitude", "" ).isEmpty( );
    }

    // ---------------------------------------------------------------- by itself

    private void tick( )
    {
        final LocalDateTime now = LocalDateTime.now( );
        final LocalDateTime slot = latestSlot( config.get( "clima.horarios", "" ), now );
        if( slot != null && slot.isAfter( handled ) )
        {
            handled = slot;
            due = true;
            tries = 0;
            nextTry = 0;
        }
        if( !due || busy || LockService.isBusy( ) || System.currentTimeMillis( ) < nextTry
            || ( Platform.isWindows( ) && LockService.idleMillis( ) > 60_000 ) )
        {
            return;
        }
        if( !hasCity( ) )
        {
            if( !asked )
            {
                asked = Assistant.askWeatherCity( ); // false = its bubble is being used: a little later
            }
            return;
        }
        busy = true;
        CompletableFuture.supplyAsync( this::fetch ).whenComplete( ( report, error ) -> SwingUtilities.invokeLater( ( ) ->
        {
            busy = false;
            if( error == null )
            {
                due = false;
                Assistant.sayFrom( "clima", report.title( ), report.message( ), report.gesture( ) );
                return;
            }
            log.log( Level.WARNING, "No weather", error );
            nextTry = System.currentTimeMillis( ) + 2 * 60_000L;
            if( ++tries >= MAX_TRIES )
            {
                due = false; // without internet it says nothing; the next time comes
            }
        } ) );
    }

    /** The last of these times ("11:00,17:00") that passed today and is still worth telling, or null. */
    static LocalDateTime latestSlot( final String times, final LocalDateTime now )
    {
        LocalDateTime latest = null;
        for( final String part : times.split( "," ) )
        {
            final String text = part.strip( );
            try
            {
                final LocalDateTime slot = now.toLocalDate( ).atTime( LocalTime.parse( text.length( ) == 4 ? "0" + text : text ) );
                if( !slot.isAfter( now ) && slot.plus( STILL_USEFUL ).isAfter( now ) && ( latest == null || slot.isAfter( latest ) ) )
                {
                    latest = slot;
                }
            }
            catch( final DateTimeParseException e )
            {
                log.log( Level.FINE, "Not a time in clima.horarios: {0}", text );
            }
        }
        return latest;
    }

    // ---------------------------------------------------------------- when asked

    /** The weather now. Takes a moment: not on the Swing thread. */
    Report now( )
    {
        try
        {
            return fetch( );
        }
        catch( final RuntimeException e )
        {
            log.log( Level.WARNING, "No weather", e );
            return new Report( "Não consegui ver o clima agora.", "Confira a internet e peça de novo.", "nao-entendi" );
        }
    }

    /** Looks for the city, keeps it and tells its weather. @return what to say meanwhile */
    String setCity( final String answer )
    {
        if( answer == null || answer.isBlank( ) )
        {
            return "Tá bom. Se quiser depois, é só clicar em Clima no meu menu.";
        }
        CompletableFuture.supplyAsync( ( ) -> changeCity( answer ) ).thenAccept( report -> SwingUtilities.invokeLater( ( ) ->
        {
            if( hasCity( ) )
            {
                due = false; // just told
            }
            Assistant.say( report.title( ), report.message( ), report.gesture( ) );
        } ) );
        return "Procurando...";
    }

    private Report changeCity( final String answer )
    {
        try
        {
            final JsonObject city = find( answer );
            if( city == null )
            {
                return new Report( "Não achei essa cidade.", "Escreva o nome dela e o estado, por exemplo: Campinas, SP.", "nao-entendi" );
            }
            final String name = city.get( "name" ).getAsString( );
            config.set( "clima.cidade", name );
            config.set( "clima.latitude", city.get( "latitude" ).getAsString( ) );
            config.set( "clima.longitude", city.get( "longitude" ).getAsString( ) );
            final Report report = now( );
            final String region = city.has( "admin1" ) ? ", " + city.get( "admin1" ).getAsString( ) : "";
            return new Report( report.title( ), report.message( ) + "\n(" + name + region + ". Para trocar: Assistente > Trocar a cidade do clima)",
                               report.gesture( ) );
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "City not set", e );
            return new Report( "Não consegui procurar a cidade agora.", "Confira a internet e tente de novo.", "nao-entendi" );
        }
    }

    /** "Campinas, SP", "campinas sp", "Campinas - São Paulo", or only "Campinas" (the largest one, Brazil first). */
    static JsonObject find( final String answer )
    {
        String name = answer.strip( );
        String state = "";
        final String[] parts = name.split( "\\s*[,/]\\s*|\\s+-\\s+", 2 );
        if( parts.length == 2 )
        {
            name = parts[ 0 ].strip( );
            state = Assistant.normalize( parts[ 1 ] );
        }
        else if( name.matches( ".+[\\s-]\\p{L}{2}" ) && STATES.containsKey( name.substring( name.length( ) - 2 ).toLowerCase( Locale.ROOT ) ) )
        {
            state = name.substring( name.length( ) - 2 ).toLowerCase( Locale.ROOT );
            name = name.substring( 0, name.length( ) - 3 ).strip( );
        }
        return choose( get( "https://geocoding-api.open-meteo.com/v1/search?count=50&language=pt&format=json&name=" + encode( name ) ),
                       STATES.getOrDefault( state, state ) );
    }

    private static JsonObject choose( final JsonObject found, final String state )
    {
        JsonObject first = null;
        for( final JsonElement element : found.has( "results" ) ? found.getAsJsonArray( "results" ) : new JsonArray( ) )
        {
            final JsonObject city = element.getAsJsonObject( );
            if( !state.isEmpty( ) )
            {
                // Another state would be another city: better to say it was not found
                if( state.equals( text( city, "admin1" ) ) || state.equals( text( city, "country" ) ) )
                {
                    return city;
                }
            }
            else if( "br".equals( text( city, "country_code" ) ) )
            {
                return city;
            }
            else if( first == null )
            {
                first = city;
            }
        }
        return first;
    }

    private static String text( final JsonObject city, final String key )
    {
        return city.has( key ) ? Assistant.normalize( city.get( key ).getAsString( ) ) : "";
    }

    // ---------------------------------------------------------------- Open-Meteo

    private Report fetch( )
    {
        return describe( config.get( "clima.cidade", "Clima" ), forecast( config.get( "clima.latitude", "" ), config.get( "clima.longitude", "" ) ) );
    }

    static JsonObject forecast( final String latitude, final String longitude )
    {
        return get( "https://api.open-meteo.com/v1/forecast?latitude=" + encode( latitude ) + "&longitude=" + encode( longitude )
                    + "&current=temperature_2m,apparent_temperature,weather_code&hourly=precipitation_probability"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=2" );
    }

    private static String encode( final String text )
    {
        return URLEncoder.encode( text, StandardCharsets.UTF_8 );
    }

    private static JsonObject get( final String url )
    {
        try
        {
            final HttpResponse<String> response = HTTP.send( HttpRequest.newBuilder( URI.create( url ) ).timeout( Duration.ofSeconds( 15 ) ).build( ),
                                                             HttpResponse.BodyHandlers.ofString( StandardCharsets.UTF_8 ) );
            if( response.statusCode( ) != 200 )
            {
                throw new IllegalStateException( "Open-Meteo answered " + response.statusCode( ) );
            }
            return JsonParser.parseString( response.body( ) ).getAsJsonObject( );
        }
        catch( final IOException e )
        {
            throw new IllegalStateException( "Open-Meteo not reached", e );
        }
        catch( final InterruptedException e )
        {
            Thread.currentThread( ).interrupt( );
            throw new IllegalStateException( e );
        }
    }

    /** Until 17:00 the rest of the day; from then on the night and tomorrow. */
    static Report describe( final String city, final JsonObject data )
    {
        final JsonObject current = data.getAsJsonObject( "current" );
        final JsonObject daily = data.getAsJsonObject( "daily" );
        final int hour = LocalDateTime.parse( current.get( "time" ).getAsString( ) ).getHour( );
        final long degrees = Math.round( current.get( "temperature_2m" ).getAsDouble( ) );
        final long feels = Math.round( current.get( "apparent_temperature" ).getAsDouble( ) );
        final int code = current.get( "weather_code" ).getAsInt( );

        final String title = city + ": " + degrees + "° agora, " + sky( code )
                             + ( Math.abs( feels - degrees ) >= 3 ? " (parece " + feels + "°)" : "" ) + ".";

        final JsonArray chances = data.getAsJsonObject( "hourly" ).getAsJsonArray( "precipitation_probability" );
        int chance = 0;
        int when = hour;
        for( int i = hour; i < Math.min( 24, chances.size( ) ); i++ )
        {
            if( !chances.get( i ).isJsonNull( ) && chances.get( i ).getAsInt( ) > chance )
            {
                chance = chances.get( i ).getAsInt( );
                when = i;
            }
        }
        final String rain = raining( code ) ? "Leva guarda-chuva se for sair!"
                            : chance < 20 ? "Não deve chover."
                            : chance < 50 ? "Pouca chance de chuva (" + chance + "%)."
                            : "Chance de chuva de " + chance + "%" + ( when > hour ? ", mais perto das " + when + "h" : "" ) + ". Leva guarda-chuva!";

        final String message = hour < 17
                ? "Hoje: de " + degrees( daily, "temperature_2m_min", 0 ) + " a " + degrees( daily, "temperature_2m_max", 0 ) + ". " + rain
                : "Hoje: " + rain.substring( 0, 1 ).toLowerCase( Locale.ROOT ) + rain.substring( 1 ) + "\nAmanhã: "
                  + sky( daily.getAsJsonArray( "weather_code" ).get( 1 ).getAsInt( ) ) + ", de " + degrees( daily, "temperature_2m_min", 1 )
                  + " a " + degrees( daily, "temperature_2m_max", 1 ) + tomorrowRain( daily );

        return new Report( title, message, feels >= 30 ? "leque" : feels <= 15 ? "frio" : "falando" );
    }

    private static String tomorrowRain( final JsonObject daily )
    {
        final JsonElement chance = daily.getAsJsonArray( "precipitation_probability_max" ).get( 1 );
        return chance.isJsonNull( ) ? "." : ", chance de chuva de " + chance.getAsInt( ) + "%.";
    }

    private static String degrees( final JsonObject daily, final String key, final int day )
    {
        return Math.round( daily.getAsJsonArray( key ).get( day ).getAsDouble( ) ) + "°";
    }

    private static boolean raining( final int code )
    {
        return code >= 51 && code <= 67 || code >= 80 && code <= 82 || code >= 95;
    }

    /** WMO weather codes, in words. */
    static String sky( final int code )
    {
        return switch( code )
        {
            case 0 -> "céu limpo";
            case 1 -> "poucas nuvens";
            case 2 -> "parcialmente nublado";
            case 3 -> "nublado";
            case 45, 48 -> "neblina";
            case 51, 53, 55, 56, 57 -> "garoa";
            case 61, 80 -> "chuva fraca";
            case 63, 66, 81 -> "chuva";
            case 65, 67, 82 -> "chuva forte";
            case 71, 73, 75, 77, 85, 86 -> "neve";
            case 95, 96, 99 -> "tempestade";
            default -> "tempo instável";
        };
    }
}
