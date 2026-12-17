package com.group_finity.mascot.assistant;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

/**
 * "Aizen, me lembra em 20 minutos de ligar pro cliente." Reminders are kept in
 * ~/.shimeji-notify/lembretes.json, so they survive a restart.
 */
final class Reminders
{
    private static final Logger log = Logger.getLogger( Reminders.class.getName( ) );
    private static final Gson GSON = new Gson( );
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern( "HH:mm" );

    /** One reminder; when = epoch milliseconds. */
    record Reminder( long when, String text )
    {
    }

    private final Path file;
    private final List<Reminder> reminders = new ArrayList<>( );

    Reminders( final Path dir )
    {
        this.file = dir.resolve( "lembretes.json" );
        load( );
    }

    synchronized String add( final LocalDateTime when, final String text )
    {
        reminders.add( new Reminder( when.atZone( ZoneId.systemDefault( ) ).toInstant( ).toEpochMilli( ), text ) );
        reminders.sort( Comparator.comparingLong( Reminder::when ) );
        save( );
        return "Combinado! Às " + when.format( HOUR ) + day( when ) + " eu te lembro: " + text;
    }

    /** "", " de amanhã" or " de 19/12". */
    private static String day( final LocalDateTime when )
    {
        final LocalDate date = when.toLocalDate( );
        if( date.equals( LocalDate.now( ) ) )
        {
            return "";
        }
        return date.equals( LocalDate.now( ).plusDays( 1 ) ) ? " de amanhã" : " de " + date.format( java.time.format.DateTimeFormatter.ofPattern( "dd/MM" ) );
    }

    /** Removes and returns the reminders whose time has come. */
    synchronized List<Reminder> takeDue( )
    {
        final long now = System.currentTimeMillis( );
        final List<Reminder> due = new ArrayList<>( );
        reminders.removeIf( reminder ->
        {
            if( reminder.when( ) <= now )
            {
                due.add( reminder );
                return true;
            }
            return false;
        } );
        if( !due.isEmpty( ) )
        {
            save( );
        }
        return due;
    }

    synchronized String describe( )
    {
        if( reminders.isEmpty( ) )
        {
            return "Você não tem lembretes.";
        }
        final StringBuilder text = new StringBuilder( "Seus lembretes:" );
        for( final Reminder reminder : reminders )
        {
            final LocalDateTime when = LocalDateTime.ofInstant( Instant.ofEpochMilli( reminder.when( ) ), ZoneId.systemDefault( ) );
            text.append( "\n• " ).append( when.format( HOUR ) ).append( day( when ) ).append( " — " ).append( reminder.text( ) );
        }
        return text.toString( );
    }

    synchronized String clear( )
    {
        final int count = reminders.size( );
        reminders.clear( );
        save( );
        return count == 0 ? "Não tinha lembretes." : "Apaguei " + count + ( count == 1 ? " lembrete." : " lembretes." );
    }

    private void load( )
    {
        if( !Files.exists( file ) )
        {
            return;
        }
        try
        {
            final Type type = new TypeToken<List<Reminder>>( ) { }.getType( );
            final List<Reminder> saved = GSON.fromJson( Files.readString( file, StandardCharsets.UTF_8 ), type );
            if( saved != null )
            {
                reminders.addAll( saved );
            }
        }
        catch( final IOException | RuntimeException e )
        {
            log.log( Level.WARNING, "Could not read the reminders", e );
        }
    }

    private void save( )
    {
        try
        {
            Files.writeString( file, GSON.toJson( reminders ), StandardCharsets.UTF_8 );
        }
        catch( final IOException e )
        {
            log.log( Level.WARNING, "Could not save the reminders", e );
        }
    }
}
