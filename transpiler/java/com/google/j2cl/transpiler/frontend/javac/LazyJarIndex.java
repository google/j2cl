/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler.frontend.javac;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.READ;

import com.google.common.collect.ImmutableList;
import com.sun.tools.javac.file.BaseFileManager;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import javax.lang.model.SourceVersion;
import javax.tools.JavaFileObject;
import javax.tools.JavaFileObject.Kind;
import org.jspecify.annotations.Nullable;

/**
 * Lazy raw Central Directory (CEN) package index over a contiguous run of classpath JARs.
 *
 * <p>Only package directory names are decoded during the initial scan; individual entry names and
 * {@link LazyJarFileObject} instances are created lazily per package on first query, and entry
 * bytes are read on demand through a shared {@link FileChannelPool}.
 */
final class LazyJarIndex implements FastClassPathFileManager.ClassPathSegment {

  // Small classpaths scan faster sequentially without ForkJoinPool dispatch overhead; larger
  // classpaths benefit from parallel CEN scanning. Note that scanAll() uses parallelStream(), which
  // runs on the common ForkJoinPool (shared across concurrent compilations in persistent workers).
  private static final int PARALLEL_SCAN_THRESHOLD = 64;

  private final BaseFileManager fileManager;
  private final FileChannelPool channelPool;
  private final Map<String, PackageNode> packages = new HashMap<>();

  LazyJarIndex(BaseFileManager fileManager, FileChannelPool channelPool, List<JarScan> scans) {
    this.fileManager = fileManager;
    this.channelPool = channelPool;
    for (JarScan scan : scans) {
      scan.packages.forEach((name, cdindices) ->
          packages
              .computeIfAbsent(name, k -> new PackageNode())
              .jarEntries
              .add(new JarEntries(scan.cd, cdindices)));
    }
  }

  /**
   * Scans paths into {@link JarScan}s (in parallel for large classpaths), returning {@code null}
   * for non-JAR paths or JARs that require fallback delegation.
   */
  static List<@Nullable JarScan> scanAll(List<Path> paths) {
    return (paths.size() >= PARALLEL_SCAN_THRESHOLD ? paths.parallelStream() : paths.stream())
        .map(JarScan::tryScan)
        .toList();
  }

  @Override
  public void list(String packageName, Set<Kind> kinds, boolean recurse, List<JavaFileObject> out) {
    String dirName = packageName.replace('.', '/');
    if (!recurse) {
      PackageNode pkg = packages.get(dirName);
      if (pkg != null) {
        pkg.collectMatching(kinds, out);
      }
      return;
    }
    // Note: recursive listing iterates packages in HashMap order rather than JavacFileManager's
    // per-container walk order; classpath order is still preserved within each package, which is
    // what shadowing depends on.
    String prefix = dirName + "/";
    packages.forEach((key, pkg) -> {
      if (dirName.isEmpty() || key.equals(dirName) || key.startsWith(prefix)) {
        pkg.collectMatching(kinds, out);
      }
    });
  }

  @Override
  public @Nullable JavaFileObject getJavaFileForInput(String className, Kind kind) {
    return lookupEntry(className.replace('.', '/') + kind.extension);
  }

  @Override
  public @Nullable JavaFileObject getFileForInput(String packageName, String relativeName) {
    return lookupEntry(
        packageName.isEmpty() ? relativeName : packageName.replace('.', '/') + '/' + relativeName);
  }

  @Override
  public void close() {
    // Shared FileChannelPool lifecycle is owned by FastClassPathFileManager.
  }

  private @Nullable LazyJarFileObject lookupEntry(String entryName) {
    int lastSlash = entryName.lastIndexOf('/');
    PackageNode pkg = packages.get(lastSlash < 0 ? "" : entryName.substring(0, lastSlash));
    return pkg == null ? null : pkg.byEntryName().get(entryName);
  }

  /** The CEN offsets of a single JAR's entries in a package. */
  private record JarEntries(Zip.CentralDirectory cd, IntStream.Builder cdindices) {}

  /** A package directory whose JAR entries are decoded lazily on first query. */
  private final class PackageNode {
    // Entries per JAR in classpath order; released once the file objects are created.
    private @Nullable List<JarEntries> jarEntries = new ArrayList<>(1);
    private @Nullable ImmutableList<LazyJarFileObject> fileObjects;
    private @Nullable Map<String, LazyJarFileObject> byEntryName;

    void collectMatching(Set<Kind> kinds, List<JavaFileObject> out) {
      for (LazyJarFileObject fo : fileObjects()) {
        if (kinds.contains(fo.getKind())) {
          out.add(fo);
        }
      }
    }

    ImmutableList<LazyJarFileObject> fileObjects() {
      if (fileObjects == null) {
        // IntStream.Builder.build() is single-use; caching fileObjects and clearing jarEntries
        // guarantees each builder is consumed at most once while also releasing scan metadata.
        ImmutableList.Builder<LazyJarFileObject> builder = ImmutableList.builder();
        for (JarEntries entries : jarEntries) {
          int[] cdindices = entries.cdindices().build().toArray();
          if (cdindices.length == 1) {
            builder.add(
                new LazyJarFileObject(fileManager, channelPool, entries.cd(), cdindices[0]));
          } else {
            // Within a single JAR, ZipFileSystem deduplicates duplicate entry names (last entry
            // wins), while distinct JARs remain in classpath order (first JAR wins).
            Map<String, LazyJarFileObject> perJar =
                LinkedHashMap.newLinkedHashMap(cdindices.length);
            for (int cdindex : cdindices) {
              LazyJarFileObject fo =
                  new LazyJarFileObject(fileManager, channelPool, entries.cd(), cdindex);
              perJar.put(fo.entryName(), fo);
            }
            builder.addAll(perJar.values());
          }
        }
        fileObjects = builder.build();
        jarEntries = null;
      }
      return fileObjects;
    }

    Map<String, LazyJarFileObject> byEntryName() {
      if (byEntryName == null) {
        ImmutableList<LazyJarFileObject> objects = fileObjects();
        byEntryName = HashMap.newHashMap(objects.size());
        for (LazyJarFileObject fo : objects) {
          byEntryName.putIfAbsent(fo.entryName(), fo);
        }
      }
      return byEntryName;
    }
  }

  /** Raw CEN scan result for a single JAR; its {@link FileChannel} is closed before returning. */
  static final class JarScan implements Zip.EntryNameConsumer {
    final Zip.CentralDirectory cd;
    final Map<String, IntStream.Builder> packages = new HashMap<>();
    private boolean fallback = false;
    // Directory slice of the previous entry in the single byte[] that CentralDirectory.forEachEntry
    // guarantees to pass for every entry during a scan (entries are usually grouped by directory).
    // Only the offset/length are cached for the duration of forEachEntry; buf itself is not
    // retained. Initialized to -1 so the first root-package entry (dirLength == 0) still
    // initializes lastPackage.
    private int lastDirOffset;
    private int lastDirLength = -1;
    private IntStream.@Nullable Builder lastPackage; // null if not a valid package.

    private JarScan(Zip.CentralDirectory cd) {
      this.cd = cd;
    }

    static @Nullable JarScan tryScan(Path path) {
      if (!isCandidateJarPath(path)) {
        return null;
      }
      try (FileChannel chan = FileChannel.open(path, READ)) {
        Zip.CentralDirectory cd = Zip.CentralDirectory.read(path, chan);
        if (cd.hasPrependedData()) {
          return null;
        }
        JarScan scan = new JarScan(cd);
        cd.forEachEntry(scan);
        return scan.fallback ? null : scan;
      } catch (IOException e) {
        // Unreadable or malformed archive (Zip reports the latter as ZipException): delegate the
        // JAR to JavacFileManager so callers still get javac's standard diagnostics.
        return null;
      }
    }

    private static boolean isCandidateJarPath(Path path) {
      Path fileNamePath = path.getFileName();
      if (fileNamePath == null) {
        return false;
      }
      String fileName = fileNamePath.toString();
      return path.getFileSystem().equals(FileSystems.getDefault())
          && (fileName.endsWith(".jar") || fileName.endsWith(".zip"));
    }

    @Override
    public void accept(int cdindex, byte[] buf, int offset, int length) {
      if (fallback) {
        return;
      }
      if (length == 0 || buf[offset] == '/') {
        // Empty or leading-slash entries (e.g. "/Foo.class") are non-standard; delegate to
        // JavacFileManager.
        fallback = true;
        return;
      }
      int end = offset + length;
      if (buf[end - 1] == '/') {
        // Skip directory entries, but fall back if they contain "//", "." or ".." segments, which
        // ZipFileSystem normalizes or rejects.
        if (hasEmptyOrDotSegment(buf, offset, end - 1)) {
          fallback = true;
        }
        return;
      }
      int dirLength = dirLength(buf, offset, length);
      int fileStart = dirLength == 0 ? offset : offset + dirLength + 1;
      if (isDotSegment(buf, fileStart, end - fileStart)) {
        // ZipFileSystem rejects "." and ".." segments with ZipException.
        fallback = true;
        return;
      }
      if (dirLength != lastDirLength
          || !Arrays.equals(
              buf, offset, offset + dirLength, buf, lastDirOffset, lastDirOffset + dirLength)) {
        if (dirLength > 0 && hasEmptyOrDotSegment(buf, offset, offset + dirLength)) {
          // "//", "." or ".." segments need ZipFileSystem normalization or ZipException validation
          // (including paths like "META-INF//versions/...").
          fallback = true;
          return;
        }
        String dirName = new String(buf, offset, dirLength, UTF_8);
        if (dirName.equals("META-INF/versions") || dirName.startsWith("META-INF/versions/")) {
          // Conservatively treat any JAR containing META-INF/versions as multi-release and
          // delegate to JavacFileManager without parsing MANIFEST.MF for "Multi-Release: true".
          fallback = true;
          return;
        }
        lastDirOffset = offset;
        lastDirLength = dirLength;
        lastPackage =
            isValidPackageDir(dirName)
                ? packages.computeIfAbsent(dirName, k -> IntStream.builder())
                : null;
      }
      if (lastPackage == null) {
        return;
      }
      if (!cd.isSupportedEntry(cdindex)) {
        fallback = true;
        return;
      }
      lastPackage.add(cdindex);
    }

    /** Whether {@code buf[start, end)} has an empty, "." or ".." '/'-separated segment. */
    private static boolean hasEmptyOrDotSegment(byte[] buf, int start, int end) {
      int segmentStart = start;
      for (int i = start; i <= end; i++) {
        if (i == end || buf[i] == '/') {
          int segmentLength = i - segmentStart;
          if (segmentLength == 0 || isDotSegment(buf, segmentStart, segmentLength)) {
            return true;
          }
          segmentStart = i + 1;
        }
      }
      return false;
    }

    /** Whether the non-empty segment {@code buf[start, start + length)} is "." or "..". */
    private static boolean isDotSegment(byte[] buf, int start, int length) {
      return buf[start] == '.' && (length == 1 || (length == 2 && buf[start + 1] == '.'));
    }

    // Kept as a small helper so HotSpot JIT-compiles the inner scan loop independently of accept().
    private static int dirLength(byte[] buf, int offset, int length) {
      for (int i = offset + length - 1; i >= offset; i--) {
        if (buf[i] == '/') {
          return i - offset;
        }
      }
      return 0;
    }

    /** Whether every {@code /}-separated segment is a valid identifier, as JavacFileManager. */
    private static boolean isValidPackageDir(String dirName) {
      if (dirName.isEmpty()) {
        return true;
      }
      for (String part : dirName.split("/", -1)) {
        if (!SourceVersion.isIdentifier(part)) {
          return false;
        }
      }
      return true;
    }
  }
}
