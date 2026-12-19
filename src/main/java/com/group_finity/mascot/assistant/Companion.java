package com.group_finity.mascot.assistant;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Random;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.lock.LockService;
import com.group_finity.mascot.notify.NotificationCenter;
import com.group_finity.mascot.notify.NotifyConfig;
import com.group_finity.mascot.notify.NotifyService;
import com.sun.jna.Platform;

/**
 * What makes the shimeji feel alive: it greets you in the morning, reminds you to take
 * breaks, dozes off when you leave and wakes up when you come back, celebrates a build
 * that went up and mourns one that failed, keeps quiet in focus mode and says your
 * reminders. Runs on the Swing thread, once every few seconds.
 */
public final class Companion
{
    private static final Logger log = Logger.getLogger( Companion.class.getName( ) );
    private static final Random RANDOM = new Random( );

    /** Behaviours to try for each mood, in order (image sets name them differently). */
    private static final String[] HAPPY = { "ChaseMouse", "Jumping" };
    private static final String[] SAD = { "crankyonthebottomleftwhilerunning", "imcrankybottomleft", "SitDown" };
    private static final String[] SLEEP = { "sleeponthebottomleftwhilerunning", "imsleepyonbottomleft", "LieDown",
                                            "SprawlLine", "SitDown" };
    private static final String[] AWAKE = { "StandUp", "Stand" };
    private static final String[] QUIET = { "WalkRightAndSit", "SitDown" };

    private static Companion instance;

    private final Reminders reminders;
    private final int breakMinutes;
    private final int napMinutes;
    private final boolean greetings;

    private long activeSince = System.currentTimeMillis( );
    private LocalDate greetedOn;
    private boolean napping;
    private long focusUntil;

    private Companion( final NotifyConfig config, final Reminders reminders )
    {
        this.reminders = reminders;
        this.breakMinutes = Math.max( 0, config.getInt( "pausa.minutos", 50 ) );
        this.napMinutes = Math.max( 0, config.getInt( "soneca.minutos", 10 ) );
        this.greetings = config.getBoolean( "humor.saudacoes", true );
    }

    static synchronized void start( final NotifyConfig config, final Reminders reminders )
    {
        if( instance != null )
        {
            return;
        }
        instance = new Companion( config, reminders );
        final Timer timer = new Timer( 5000, e -> instance.tick( ) );
        timer.setInitialDelay( 8000 );
        timer.start( );
    }

    // ---------------------------------------------------------------- reactions

    /** "feliz": celebrates (runs to you); "triste": sulks. Any thread. */
    public static void react( final String mood )
    {
        if( mood == null )
        {
            return;
        }
        SwingUtilities.invokeLater( ( ) ->
        {
            final Mascot mascot = mascot( );
            if( mascot == null )
            {
                return;
            }
            if( mascot.hasGesture( "falando" ) )
            {
                // While it talks it is already doing the gesture of what it says
                if( !mascot.isTalking( ) )
                {
                    mascot.gesture( gestureOf( null, mood ), false );
                }
                return;
            }
            switch( mood.toLowerCase( java.util.Locale.ROOT ) )
            {
                case "feliz", "happy" -> mascot.tryBehaviors( HAPPY );
                case "triste", "sad" -> mascot.tryBehaviors( SAD );
                default -> log.log( Level.FINE, "Unknown mood {0}", mood );
            }
        } );
    }

    /** The gesture of an announcement with a mood, or null for the usual one of its source. */
    public static String gestureOf( final String source, final String mood )
    {
        return switch( mood == null ? "" : mood.toLowerCase( java.util.Locale.ROOT ) )
        {
            case "feliz", "happy" -> "comemorar";
            case "triste", "sad" -> "servidor".equals( source ) ? "build-quebrou" : "triste";
            default -> null;
        };
    }

    private static Mascot mascot( )
    {
        try
        {
            final Mascot mascot = Main.getInstance( ).getManager( ).findMessenger( );
            return mascot != null && mascot.getScreenBounds( ) != null ? mascot : null;
        }
        catch( final RuntimeException e )
        {
            return null;
        }
    }

    // ---------------------------------------------------------------- conversation

    private static final String[] SULK = { "crankyonthebottomleftwhilerunning", "imcrankybottomleft", "SitDown" };
    private static Timer sulkTimer;

    /**
     * While a conversation with another computer is open, the shimeji sits there sulking
     * (it stops after reaching its spot). Swing thread.
     */
    static void sulk( final boolean on )
    {
        if( sulkTimer != null )
        {
            sulkTimer.stop( );
            sulkTimer = null;
        }
        final Mascot mascot = mascot( );
        if( mascot == null )
        {
            return;
        }
        if( !on )
        {
            mascot.setTalking( false );
            if( mascot.isPosing( ) )
            {
                mascot.tryBehaviors( AWAKE );
            }
            return;
        }
        mascot.setTalking( false );
        if( mascot.gesture( "triste", true ) )
        {
            sulkTimer = new Timer( 5000, e ->
            {
                if( ConversationWindow.anyOpen( ) )
                {
                    keepDoing( "triste" ); // back to it after a message or after being dragged
                }
            } );
            sulkTimer.start( );
            return;
        }
        mascot.tryBehaviors( SULK );
        // Once it has sat down (a few seconds), it stays like that; checked again now and then
        sulkTimer = new Timer( 6000, e ->
        {
            if( ConversationWindow.anyOpen( ) && !mascot.isTalking( ) )
            {
                mascot.setTalking( true );
            }
        } );
        sulkTimer.setInitialDelay( 5000 );
        sulkTimer.start( );
    }

    /** Someone on another computer asked for attention: the shimeji shakes and says so. */
    static void nudged( final String from )
    {
        final Mascot mascot = mascot( );
        if( mascot != null )
        {
            mascot.shake( );
        }
        java.awt.Toolkit.getDefaultToolkit( ).beep( );
        Assistant.sayFrom( "mensagem", ( from == null ? "Alguém" : from ) + " chamou sua atenção!", null );
        ConversationWindow.shakeOpen( from );
    }

    // ---------------------------------------------------------------- focus mode

    /** In focus mode or napping: no games then. */
    static boolean isQuiet( )
    {
        final Companion companion = instance;
        return companion != null && ( companion.napping || companion.focusUntil > System.currentTimeMillis( ) );
    }

    static String startFocus( final int minutes )
    {
        final Companion companion = instance;
        final NotificationCenter center = NotifyService.center( );
        if( companion == null || center == null )
        {
            return "Agora não consigo.";
        }
        companion.focusUntil = System.currentTimeMillis( ) + minutes * 60_000L;
        center.setHolding( true );
        final Mascot mascot = mascot( );
        if( mascot != null && !mascot.gesture( "ler", true ) )
        {
            mascot.tryBehaviors( QUIET );
        }
        return "Modo foco por " + minutes + " minutos. Vou guardar os avisos e ficar quietinho.";
    }

    static String endFocus( )
    {
        final Companion companion = instance;
        if( companion == null || companion.focusUntil == 0 )
        {
            return "Você não está em modo foco.";
        }
        companion.finishFocus( false );
        return "";
    }

    private void finishFocus( final boolean timeUp )
    {
        focusUntil = 0;
        final NotificationCenter center = NotifyService.center( );
        final int kept = center == null ? 0 : center.heldCount( );
        Assistant.say( timeUp ? "Fim do foco! Hora de uma pausa." : "Foco encerrado.",
                       kept == 0 ? "Não chegou nenhum aviso." : kept == 1 ? "Chegou 1 aviso, vou te contar." : "Chegaram " + kept + " avisos, vou te contar.",
                       "alongar" );
        if( center != null )
        {
            center.setHolding( false );
        }
        activeSince = System.currentTimeMillis( );
    }

    // ---------------------------------------------------------------- every few seconds

    private void tick( )
    {
        try
        {
            final long now = System.currentTimeMillis( );
            for( final Reminders.Reminder reminder : reminders.takeDue( ) )
            {
                Assistant.sayFrom( "lembrete", reminder.text( ), "" );
                react( "feliz" );
            }

            if( focusUntil != 0 && now >= focusUntil )
            {
                finishFocus( true );
            }

            if( !Platform.isWindows( ) || LockService.isBusy( ) )
            {
                return;
            }
            // Reading in focus mode, sleeping while you are away: back to it after a message or after being dragged
            if( ( focusUntil != 0 || napping ) && !ConversationWindow.anyOpen( ) )
            {
                keepDoing( focusUntil != 0 ? "ler" : "dormir" );
            }
            final long idle = LockService.idleMillis( );

            // Dozes off when you leave, wakes up when you come back
            if( napMinutes > 0 && !napping && idle >= napMinutes * 60_000L && focusUntil == 0 )
            {
                final Mascot mascot = mascot( );
                if( mascot != null && ( mascot.gesture( "dormir", true ) || mascot.tryBehaviors( SLEEP ) ) )
                {
                    napping = true;
                }
            }
            else if( napping && idle < 3000 )
            {
                napping = false;
                wakeUp( );
            }

            // Breaks: after this long using the computer without a 5-minute stop
            if( idle >= 5 * 60_000L )
            {
                activeSince = now;
            }
            else if( breakMinutes > 0 && focusUntil == 0 && now - activeSince >= breakMinutes * 60_000L )
            {
                activeSince = now;
                Assistant.say( pick( BREAK_LINES ), "Você está no computador há " + PcStatus.duration( breakMinutes * 60_000L ) + " direto.", "alongar" );
            }

            // Mood of the day: the first greeting of the day
            if( greetings && idle < 60_000 && !LocalDate.now( ).equals( greetedOn ) )
            {
                greetedOn = LocalDate.now( );
                Assistant.say( greeting( ), dayLine( ), "acenar" );
            }
        }
        catch( final RuntimeException | LinkageError e )
        {
            log.log( Level.WARNING, "Companion error", e );
        }
    }

    private static void keepDoing( final String gesture )
    {
        final Mascot mascot = mascot( );
        if( mascot != null && !mascot.isTalking( ) && !mascot.isPosing( ) )
        {
            mascot.gesture( gesture, true );
        }
    }

    private void wakeUp( )
    {
        final Mascot mascot = mascot( );
        if( mascot != null )
        {
            mascot.tryBehaviors( AWAKE );
        }
        if( !LockService.isEnabled( ) )
        {
            Assistant.say( pick( WAKE_LINES ), null, "acordar" );
        }
    }

    private static final List<String> BREAK_LINES = List.of(
            "Levanta um pouco, bebe uma água!",
            "Hora de esticar as pernas!",
            "Pausa! Olha pela janela um minutinho.",
            "Seus olhos pediram um descanso." );

    private static final List<String> WAKE_LINES = List.of(
            "Ah! Voltou! Eu não tava dormindo, tava só descansando os olhos...",
            "Hã? Ah, oi! Tava cochilando aqui.",
            "Bem-vindo de volta! Já tava com saudade." );

    private static String greeting( )
    {
        final String name = LockService.userName( ).isEmpty( ) ? "" : ", " + LockService.userName( );
        final int hour = LocalTime.now( ).getHour( );
        if( hour < 5 )
        {
            return "Acordado a essa hora" + name + "?";
        }
        return ( hour < 12 ? "Bom dia" : hour < 18 ? "Boa tarde" : "Boa noite" ) + name + "!";
    }

    private static String dayLine( )
    {
        final DayOfWeek day = LocalDate.now( ).getDayOfWeek( );
        return switch( day )
        {
            case MONDAY -> pick( List.of( "Segunda-feira... vamos com calma.", "Semana nova, bora!" ) );
            case WEDNESDAY -> "Metade da semana já foi!";
            case FRIDAY -> pick( List.of( "Sexta-feira, hein? Falta pouco!", "Sextou!" ) );
            case SATURDAY, SUNDAY -> "Trabalhando no fim de semana? Não exagera, hein.";
            default -> pick( List.of( "Bora fazer um dia bom.", "Tô aqui se precisar." ) );
        };
    }

    private static String pick( final List<String> lines )
    {
        return lines.get( RANDOM.nextInt( lines.size( ) ) );
    }
}
