package com.group_finity.mascot.assistant;

import java.util.Map;

/** Numbers said or typed in Portuguese ("vinte e cinco", "25", "meia"). */
final class PortugueseNumbers
{
    private static final Map<String, Integer> UNITS = Map.ofEntries(
            Map.entry( "zero", 0 ), Map.entry( "um", 1 ), Map.entry( "uma", 1 ), Map.entry( "dois", 2 ), Map.entry( "duas", 2 ),
            Map.entry( "tres", 3 ), Map.entry( "quatro", 4 ), Map.entry( "cinco", 5 ), Map.entry( "seis", 6 ),
            Map.entry( "sete", 7 ), Map.entry( "oito", 8 ), Map.entry( "nove", 9 ), Map.entry( "dez", 10 ),
            Map.entry( "onze", 11 ), Map.entry( "doze", 12 ), Map.entry( "treze", 13 ), Map.entry( "catorze", 14 ),
            Map.entry( "quatorze", 14 ), Map.entry( "quinze", 15 ), Map.entry( "dezesseis", 16 ), Map.entry( "dezessete", 17 ),
            Map.entry( "dezoito", 18 ), Map.entry( "dezenove", 19 ) );

    private static final Map<String, Integer> TENS = Map.of(
            "vinte", 20, "trinta", 30, "quarenta", 40, "cinquenta", 50, "sessenta", 60,
            "setenta", 70, "oitenta", 80, "noventa", 90 );

    /** Spoken forms offered to the voice recognizer for minutes. */
    static final String[] SPOKEN_MINUTES = { "um", "dois", "três", "cinco", "dez", "quinze", "vinte", "vinte e cinco",
                                             "trinta", "quarenta", "quarenta e cinco", "cinquenta" };

    private PortugueseNumbers( )
    {
    }

    /**
     * @param text normalized text (no accents), such as "25", "vinte e cinco" or "meia"
     * @return the number, or -1; "meia" is 0.5
     */
    static double parse( final String text )
    {
        final String value = text.strip( );
        if( value.matches( "\\d+([.,]\\d+)?" ) )
        {
            return Double.parseDouble( value.replace( ',', '.' ) );
        }
        if( value.equals( "meia" ) )
        {
            return 0.5;
        }
        int total = 0;
        boolean any = false;
        for( final String word : value.split( " " ) )
        {
            if( word.equals( "e" ) )
            {
                continue;
            }
            final Integer number = TENS.containsKey( word ) ? TENS.get( word ) : UNITS.get( word );
            if( number == null )
            {
                return -1;
            }
            total += number;
            any = true;
        }
        return any ? total : -1;
    }
}
