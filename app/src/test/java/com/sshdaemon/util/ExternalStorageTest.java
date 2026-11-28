package com.sshdaemon.util;

import static com.sshdaemon.util.ExternalStorage.getAllStorageLocations;
import static com.sshdaemon.util.ExternalStorage.getRootPath;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

class ExternalStorageTest {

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
    void reportsEachVolumeWhenMountPathsHaveDifferentLengths() {
        var contextMock = mock(Context.class);
        var primary = new File("/storage/emulated/primary-user-storage");
        var secondary = new File("/storage/SD");
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{
                new File(primary, "Android/data/com.daemon.ssh/files"),
                new File(secondary, "Android/data/com.daemon.ssh/files")
        });

        assertThat(getAllStorageLocations(contextMock), is(List.of(primary.getPath() + "/", secondary.getPath() + "/")));
    }

    @Test
    void testNullPathsAreIgnored() {
        var contextMock = mock(Context.class);
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{null, new File("/bar/suffix")});
        assertThat(getAllStorageLocations(contextMock), is(List.of("/")));
    }

    @Test
    void reportsDuplicateVolumesOnlyOnce() {
        var contextMock = mock(Context.class);
        var volume = new File("/storage/SD");
        var appDirectory = new File(volume, "Android/data/com.daemon.ssh/files");
        when(contextMock.getExternalFilesDirs(any())).thenReturn(new File[]{appDirectory, appDirectory});
        assertThat(getAllStorageLocations(contextMock), is(List.of(volume.getPath() + "/")));
    }
}
