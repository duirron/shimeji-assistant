package com.group_finity.mascot.assistant;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * The folders of this computer, for the file panel of the remote screen (two sides, as in
 * RustDesk): whoever controls this computer sees a folder, takes files from it and puts files in
 * it. The files themselves go sealed by the server, as the ones copied and pasted.
 */
final class RemoteFiles
{
    private static final int MAX_ITEMS = 5000;

    private RemoteFiles( )
    {
    }

    /**
     * A path given by the other side. Only a folder or file of this computer: not a network
     * address, which would make Windows log in somewhere else with this user.
     */
    static Path path( final String given ) throws IOException
    {
        if( given == null || given.isBlank( ) || given.startsWith( "\\\\" ) || given.startsWith( "//" ) || given.indexOf( '\0' ) >= 0 )
        {
            throw new IOException( "Esse caminho não vale." );
        }
        try
        {
            final Path path = Path.of( given ).normalize( );
            if( !path.isAbsolute( ) )
            {
                throw new IOException( "Esse caminho não vale." );
            }
            return path;
        }
        catch( final InvalidPathException e )
        {
            throw new IOException( "Esse caminho não vale." );
        }
    }

    /** What is in a folder; with no folder, the drives and the usual folders. */
    static JsonObject list( final String folder )
    {
        final JsonObject answer = new JsonObject( );
        answer.addProperty( "t", "pasta" );
        final JsonArray items = new JsonArray( );
        if( folder == null || folder.isEmpty( ) )
        {
            answer.addProperty( "p", "" );
            final Path home = Path.of( System.getProperty( "user.home" ) );
            for( final String[ ] usual : new String[ ][ ] { { "Área de trabalho", "Desktop" }, { "Documentos", "Documents" }, { "Downloads", "Downloads" },
                    { "Imagens", "Pictures" } } )
            {
                final Path path = home.resolve( usual[ 1 ] );
                if( Files.isDirectory( path ) )
                {
                    items.add( item( usual[ 0 ], path, true, 0, 0 ) );
                }
            }
            for( final File drive : File.listRoots( ) )
            {
                items.add( item( drive.getPath( ), drive.toPath( ), true, 0, 0 ) );
            }
            answer.add( "itens", items );
            return answer;
        }
        try
        {
            final Path path = path( folder );
            answer.addProperty( "p", path.toString( ) );
            final Path parent = path.getParent( );
            answer.addProperty( "pai", parent == null ? "" : parent.toString( ) );
            final List<JsonObject> found = new ArrayList<>( );
            try( Stream<Path> each = Files.list( path ) )
            {
                each.limit( MAX_ITEMS ).forEach( child ->
                {
                    try
                    {
                        final BasicFileAttributes about = Files.readAttributes( child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS );
                        if( Files.isHidden( child ) || about.isOther( ) )
                        {
                            return;
                        }
                        final boolean folderToo = about.isDirectory( ) || about.isSymbolicLink( ) && Files.isDirectory( child );
                        found.add( item( child.getFileName( ).toString( ), child, folderToo, folderToo ? 0 : about.size( ),
                                         about.lastModifiedTime( ).toMillis( ) ) );
                    }
                    catch( final IOException | RuntimeException e )
                    {
                        // one that cannot be read is left out
                    }
                } );
            }
            found.sort( Comparator.<JsonObject, Boolean>comparing( one -> !one.get( "d" ).getAsBoolean( ) )
                                  .thenComparing( one -> one.get( "n" ).getAsString( ), String.CASE_INSENSITIVE_ORDER ) );
            found.forEach( items::add );
        }
        catch( final java.nio.file.AccessDeniedException e )
        {
            answer.addProperty( "erro", "O Windows de lá não deixa abrir essa pasta." );
        }
        catch( final java.nio.file.NoSuchFileException | java.nio.file.NotDirectoryException e )
        {
            answer.addProperty( "erro", "Essa pasta não existe mais lá." );
        }
        catch( final IOException | RuntimeException e )
        {
            answer.addProperty( "erro", e.getMessage( ) != null && e.getMessage( ).endsWith( "." ) ? e.getMessage( ) : "Não consegui abrir essa pasta lá." );
        }
        answer.add( "itens", items );
        return answer;
    }

    private static JsonObject item( final String name, final Path path, final boolean folder, final long size, final long modified )
    {
        final JsonObject item = new JsonObject( );
        item.addProperty( "n", name );
        item.addProperty( "c", path.toString( ) );
        item.addProperty( "d", folder );
        if( !folder )
        {
            item.addProperty( "s", size );
            item.addProperty( "m", modified );
        }
        return item;
    }

    /** The files asked for: only files, which exist. */
    static List<File> files( final JsonElement paths ) throws IOException
    {
        final List<File> files = new ArrayList<>( );
        for( final JsonElement one : paths.getAsJsonArray( ) )
        {
            final Path path = path( one.getAsString( ) );
            if( Files.isDirectory( path ) )
            {
                throw new IOException( "Pasta não dá para trazer inteira: compacte \"" + path.getFileName( ) + "\" em um zip lá e traga o zip." );
            }
            if( !Files.isRegularFile( path ) )
            {
                throw new IOException( "O arquivo \"" + path.getFileName( ) + "\" não existe mais lá." );
            }
            files.add( path.toFile( ) );
        }
        if( files.isEmpty( ) || files.size( ) > 100 )
        {
            throw new IOException( "Escolha de 1 a 100 arquivos." );
        }
        return files;
    }

    /** A file that arrived goes into the folder, with another name if one is already there. @return where it is */
    static Path put( final Path arrived, final Path folder ) throws IOException
    {
        if( !Files.isDirectory( folder ) )
        {
            throw new IOException( "A pasta de destino não existe mais." );
        }
        final String name = FileTransfer.safeName( arrived.getFileName( ).toString( ) );
        final int dot = name.lastIndexOf( '.' );
        final String stem = dot > 0 ? name.substring( 0, dot ) : name;
        final String extension = dot > 0 ? name.substring( dot ) : "";
        for( int i = 1; i < 1000; i++ )
        {
            final Path target = folder.resolve( i == 1 ? name : stem + " (" + i + ")" + extension );
            if( !target.normalize( ).getParent( ).equals( folder.normalize( ) ) )
            {
                throw new IOException( "Esse nome de arquivo não vale." );
            }
            if( Files.exists( target, LinkOption.NOFOLLOW_LINKS ) )
            {
                continue;
            }
            try
            {
                return Files.move( arrived, target ); // never over one that is there; to another drive it copies
            }
            catch( final java.nio.file.FileAlreadyExistsException e )
            {
                // made meanwhile: the next name
            }
        }
        throw new IOException( "Já tem muitos arquivos com esse nome lá." );
    }
}
