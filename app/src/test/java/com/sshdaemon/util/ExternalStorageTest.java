package com.sshdaemon.util;

import static com.sshdaemon.util.ExternalStorage.createDirIfNotExists;
import static com.sshdaemon.util.ExternalStorage.getAllStorageLocations;
import static com.sshdaemon.util.ExternalStorage.getRootPath;
import static com.sshdaemon.util.ExternalStorage.hasMultipleStorageLocations;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;

class ExternalStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void createsMissingDirectoryAndAcceptsExistingDirectory() {
        var directory = tempDir.resolve("keys");
        assertThat(createDirIfNotExists(directory.toString()), is(true));
        assertThat(directory.toFile().isDirectory(), is(true));
        assertThat(createDirIfNotExists(directory.toString()), is(true));
    }

    @Test
    void rejectsPathOccupiedByAFile() throws Exception {
        var file = tempDir.resolve("keys").toFile();
        assertThat(file.createNewFile(), is(true));
        assertThat(createDirIfNotExists(file.getPath()), is(false));
    }

    @Test
    void testRootIsNotNull() {
        assertThat(getRootPath(), is("/"));
    }

    @Test
    void testRootIsAlwaysInList() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[0]);
        assertThat(getAllStorageLocations(contextMock).get(0), is("/"));
    }

    @Test
    void testListIsPropagatedCorrectly() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{new File("/foo/suffix"), new File("/bar/suffix")});
        assertThat(getAllStorageLocations(contextMock).get(0), is(File.separator));
    }

    @Test
    void testNullPathsAreIgnored() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{null, new File("/bar/suffix")});
        assertThat(getAllStorageLocations(contextMock).get(0), is(File.separator));
    }

    @Test
    void testNullPathsAreIgnoredInExistenceTest() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{null, new File("/bar/suffix")});
        assertThat(hasMultipleStorageLocations(contextMock), is(false));
    }

    @Test
    void testSamePathsAreIgnoredInExistenceTest() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{new File("/bar/suffix"), new File("/bar/suffix")});
        assertThat(hasMultipleStorageLocations(contextMock), is(false));
    }
}
