package com.group_finity.mascot.assistant;

import java.util.List;
import java.util.function.Function;

/**
 * Something the assistant knows how to do. Only actions in this fixed list can be run,
 * by voice, by a typed request or by another computer: nothing ever runs a command
 * that came from outside.
 *
 * @param id      short name, used by the API and in servidor.permitir (for example "anydesk")
 * @param label   what it does, shown in the list of commands
 * @param phrases what to say to run it, without the wake word (for example "abre o acesso remoto")
 * @param run     does it and returns the text the shimeji answers
 */
record AssistantAction( String id, String label, List<String> phrases, Function<AssistantAction.Args, String> run )
{
    /**
     * What came with the request.
     *
     * @param text  free text (the message to send, for example), or null
     * @param from  name of the computer that asked, or null when asked here
     * @param title a title (notices from the server), or null
     * @param mood  "feliz" or "triste" to make the shimeji react, or null
     */
    record Args( String text, String from, String title, String mood )
    {
        static final Args NONE = new Args( null, null, null, null );
    }
}
