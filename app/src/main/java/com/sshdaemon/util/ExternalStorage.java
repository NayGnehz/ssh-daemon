package com.sshdaemon.util;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public class ExternalStorage {

    public static String getRootPath() {
        var directory = Environment.getExternalStorageDirectory();
        return directory == null ? "/" : withTrailingSlash(directory);
    }

    public static List<String> getAllStorageLocations(Context context) {
        var locations = new LinkedHashSet<String>();

        for (var directory : context.getExternalFilesDirs(null)) {
            // Walk <volume>/Android/data/<package>/files independently for every mount.
            if (directory == null || !"files".equals(directory.getName())) {
                continue;
            }
            var packageDirectory = directory.getParentFile();
            var dataDirectory = packageDirectory == null ? null : packageDirectory.getParentFile();
            var androidDirectory = dataDirectory == null ? null : dataDirectory.getParentFile();
            if (androidDirectory != null && "data".equals(dataDirectory.getName())
                    && "Android".equals(androidDirectory.getName())) {
                var volume = androidDirectory.getParentFile();
                if (volume != null) {
                    locations.add(withTrailingSlash(volume));
                }
            }
        }
        if (locations.isEmpty()) {
            locations.add(getRootPath());
        }
        return new ArrayList<>(locations);
    }

    private static String withTrailingSlash(File directory) {
        var path = directory.getPath();
        return path.endsWith("/") ? path : path + "/";
    }
}
