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

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.google.common.io.Closer;
import com.sun.tools.javac.api.ClientCodeWrapper;
import com.sun.tools.javac.file.FSInfo;
import com.sun.tools.javac.file.JavacFileManager;
import com.sun.tools.javac.main.Option;
import com.sun.tools.javac.util.Context;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.FileObject;
import javax.tools.JavaFileObject;
import javax.tools.JavaFileObject.Kind;
import javax.tools.StandardLocation;
import org.jspecify.annotations.Nullable;

/**
 * A {@link JavacFileManager} that replaces eager {@code ZipFileSystem} + {@code walkFileTree}
 * indexing of classpath JARs with composed {@link LazyJarIndex} segments and lazy fallback
 * delegation.
 *
 * <p>On the first lookup for {@link StandardLocation#CLASS_PATH} (or custom {@link
 * StandardLocation#PLATFORM_CLASS_PATH}), contiguous runs of standard JARs are indexed into {@link
 * LazyJarIndex} segments backed by a shared bounded LRU {@link FileChannelPool}, while directories,
 * multi-release JARs, unsupported ZIP64/compression archives, and non-standard archives delegate
 * lazily to standard {@link JavacFileManager} segments in exact classpath order.
 *
 * <p>This is a workaround for javac's eager archive indexing on large classpaths (see OpenJDK
 * JDK-8281316 / JDK-8289279), inspired by Chromium's {@code -XDcrFastClassPath} and Turbine's
 * {@code LazyZipClassPath}. It can be removed once OpenJDK's {@code JavacFileManager} natively
 * indexes classpath JARs lazily.
 *
 * <p>Like {@link JavacFileManager}, this file manager is single-threaded: {@code locationIndices},
 * {@link LazyJarIndex} package caches, and lazy {@code uri}/{@code delegate} fields are
 * unsynchronized on purpose. Only {@link FileChannelPool} and {@link LazyJarIndex#scanAll} perform
 * concurrent work (and {@code scanAll} completes before returning to the caller thread).
 */
// Prevents JavacTool.getTask from wrapping this manager and every returned JavaFileObject in
// ClientCodeWrapper, which would break instanceof LazyJarFileObject checks in inferBinaryName /
// contains and add per-call wrapper overhead.
@ClientCodeWrapper.Trusted
final class FastClassPathFileManager extends JavacFileManager {

  /** An ordered slice of a location's classpath (either indexed JARs or a fallback delegate). */
  interface ClassPathSegment extends Closeable {
    void list(String packageName, Set<Kind> kinds, boolean recurse, List<JavaFileObject> out)
        throws IOException;

    @Nullable JavaFileObject getJavaFileForInput(String className, Kind kind) throws IOException;

    @Nullable FileObject getFileForInput(String packageName, String relativeName)
        throws IOException;
  }

  // Per-location maximum number of open FileChannels. Large J2CL compilations commonly read
  // classes from 50+ distinct classpath JARs; 128 avoids LRU eviction/reopen thrashing while
  // keeping open file descriptors bounded. Each fast location (CLASS_PATH and custom
  // PLATFORM_CLASS_PATH) owns its own pool, so total open channels can be up to 2x this value when
  // both are populated (e.g. compiling the JRE without --system).
  private static final int DEFAULT_MAX_OPEN_CHANNELS = 128;

  private final int maxOpenChannels;
  private final Map<Location, LocationIndex> locationIndices = new HashMap<>();
  // The same per-Context FSInfo that JavacFileManager uses. Looked up directly because
  // JavacFileManager.fsInfo is private on JDK 21 (later JDKs expose it as a protected field in
  // BaseFileManager).
  private final FSInfo contextFsInfo;

  FastClassPathFileManager(Context context, Charset charset) {
    this(context, charset, DEFAULT_MAX_OPEN_CHANNELS);
  }

  @VisibleForTesting
  FastClassPathFileManager(Context context, Charset charset, int maxOpenChannels) {
    super(context, /* register= */ true, charset);
    this.maxOpenChannels = maxOpenChannels;
    this.contextFsInfo = FSInfo.instance(context);
  }

  private boolean isFastLocation(Location location) {
    return location == StandardLocation.CLASS_PATH
        || (location == StandardLocation.PLATFORM_CLASS_PATH && !isDefaultBootClassPath());
  }

  @Override
  public void setLocation(Location location, Iterable<? extends File> searchpath)
      throws IOException {
    super.setLocation(location, searchpath);
    closeAndRemoveIndex(location);
  }

  @Override
  public void setLocationFromPaths(Location location, Collection<? extends Path> searchpath)
      throws IOException {
    super.setLocationFromPaths(location, searchpath);
    closeAndRemoveIndex(location);
  }

  @Override
  public boolean handleOption(Option option, String value) {
    if (javacFileManagerOptions.contains(option)) {
      try {
        closeAllIndices();
      } catch (IOException ignored) {
        // Best-effort cleanup when reconfiguring file manager options.
      }
    }
    return super.handleOption(option, value);
  }

  @Override
  public void close() throws IOException {
    try (Closer closer = Closer.create()) {
      closer.register(super::close);
      closer.register(this::closeAllIndices);
    }
  }

  @Override
  public Iterable<JavaFileObject> list(
      Location location, String packageName, Set<Kind> kinds, boolean recurse) throws IOException {
    if (!isFastLocation(location)) {
      return super.list(location, packageName, kinds, recurse);
    }
    checkNotNull(packageName);
    checkNotNull(kinds);
    List<JavaFileObject> results = new ArrayList<>();
    for (ClassPathSegment segment : segments(location)) {
      segment.list(packageName, kinds, recurse, results);
    }
    return results;
  }

  @Override
  public @Nullable JavaFileObject getJavaFileForInput(
      Location location, String className, Kind kind) throws IOException {
    if (!isFastLocation(location)) {
      return super.getJavaFileForInput(location, className, kind);
    }
    checkNotNull(className);
    checkNotNull(kind);
    if (kind != Kind.SOURCE && kind != Kind.CLASS) {
      throw new IllegalArgumentException("Invalid kind: " + kind);
    }
    for (ClassPathSegment segment : segments(location)) {
      JavaFileObject fo = segment.getJavaFileForInput(className, kind);
      if (fo != null) {
        return fo;
      }
    }
    return null;
  }

  @Override
  public @Nullable FileObject getFileForInput(
      Location location, String packageName, String relativeName) throws IOException {
    if (!isFastLocation(location)) {
      return super.getFileForInput(location, packageName, relativeName);
    }
    checkNotNull(packageName);
    if (!isRelativeUri(relativeName)) {
      throw new IllegalArgumentException("Invalid relative name: " + relativeName);
    }
    for (ClassPathSegment segment : segments(location)) {
      FileObject fo = segment.getFileForInput(packageName, relativeName);
      if (fo != null) {
        return fo;
      }
    }
    return null;
  }

  @Override
  public String inferBinaryName(Location location, JavaFileObject file) {
    if (file instanceof LazyJarFileObject jarFileObject) {
      return jarFileObject.inferBinaryName();
    }
    return super.inferBinaryName(location, file);
  }

  @Override
  public boolean contains(Location location, FileObject fo) throws IOException {
    checkNotNull(location);
    checkNotNull(fo);
    if (fo instanceof LazyJarFileObject jarFileObject) {
      if (!isFastLocation(location)) {
        // LazyJarFileObject is not a PathFileObject, so super.contains() would throw
        // IllegalArgumentException via asPath(). Return false for non-fast locations; asPath()
        // itself remains unsupported by design (to avoid opening a ZipFileSystem), while
        // getLocationForModule() already returns null for non-PathFileObject in JavacFileManager.
        return false;
      }
      Collection<? extends Path> paths = getLocationAsPaths(location);
      // Matches by Path equality (unlike Locations.contains, which calls Files.isSameFile).
      // getLocationAsPaths() is backed by Locations.SearchPath (a LinkedHashSet), so this is O(1)
      // and avoids triggering JAR indexing.
      return paths != null && paths.contains(jarFileObject.jarPath());
    }
    return super.contains(location, fo);
  }

  private List<ClassPathSegment> segments(Location location) {
    LocationIndex index = getOrBuildIndex(location);
    return index == null ? ImmutableList.of() : index.segments();
  }

  private @Nullable LocationIndex getOrBuildIndex(Location location) {
    return locationIndices.computeIfAbsent(
        location,
        l -> {
          Collection<? extends Path> paths = getLocationAsPaths(l);
          return paths == null ? null : buildIndex(paths);
        });
  }

  private LocationIndex buildIndex(Collection<? extends Path> paths) {
    List<Path> existingPaths = new ArrayList<>(paths.size());
    for (Path path : paths) {
      if (contextFsInfo.exists(path)) {
        existingPaths.add(path);
      }
    }
    List<LazyJarIndex.@Nullable JarScan> scans = LazyJarIndex.scanAll(existingPaths);

    // Group contiguous runs of scanned JARs and of fallback paths into segments.
    FileChannelPool channelPool = new FileChannelPool(maxOpenChannels);
    List<ClassPathSegment> segments = new ArrayList<>();
    int start = 0;
    for (int i = 1; i <= scans.size(); i++) {
      boolean isJarRun = scans.get(start) != null;
      if (i == scans.size() || (scans.get(i) != null) != isJarRun) {
        segments.add(
            isJarRun
                ? new LazyJarIndex(this, channelPool, scans.subList(start, i))
                : new FallbackSegment(ImmutableList.copyOf(existingPaths.subList(start, i))));
        start = i;
      }
    }
    return new LocationIndex(channelPool, segments);
  }

  private void closeAndRemoveIndex(Location location) throws IOException {
    LocationIndex removed = locationIndices.remove(location);
    if (removed != null) {
      removed.close();
    }
  }

  private void closeAllIndices() throws IOException {
    try (Closer closer = Closer.create()) {
      for (LocationIndex index : locationIndices.values()) {
        closer.register(index);
      }
    } finally {
      locationIndices.clear();
    }
  }

  private record LocationIndex(FileChannelPool channelPool, List<ClassPathSegment> segments)
      implements Closeable {
    @Override
    public void close() throws IOException {
      try (Closer closer = Closer.create()) {
        closer.register(channelPool);
        for (ClassPathSegment segment : segments) {
          closer.register(segment);
        }
      }
    }
  }

  /**
   * Lazily initialized {@link JavacFileManager} delegate for a contiguous run of fallback paths.
   */
  private final class FallbackSegment implements ClassPathSegment {
    private final ImmutableList<Path> paths;
    private @Nullable JavacFileManager delegate;

    FallbackSegment(ImmutableList<Path> paths) {
      this.paths = paths;
    }

    private JavacFileManager delegate() throws IOException {
      if (delegate == null) {
        // Use a fresh Context so the delegate does not overwrite this manager in the outer Context.
        Context subContext = new Context();
        // Reuse the outer FSInfo cache and JavacParser's getJarClassPath() override.
        subContext.put(FSInfo.class, contextFsInfo);
        // Only charset (via constructor) and --multi-release affect classpath lookups; Log and
        // DiagnosticListener are not forwarded because fallback segments are only queried for
        // classpath entries, never for source diagnostics.
        JavacFileManager fm = new JavacFileManager(subContext, /* register= */ true, charset);
        if (multiReleaseValue != null) {
          fm.handleOption(
              Option.MULTIRELEASE.primaryName, ImmutableList.of(multiReleaseValue).iterator());
        }
        // Use PLATFORM_CLASS_PATH rather than CLASS_PATH: BootClassPathLocationHandler.setPaths
        // never enables manifest Class-Path expansion and disables path warnings across all JDKs
        // (including stock OpenJDK), while JavacFileManager lookup semantics are identical.
        fm.setLocationFromPaths(StandardLocation.PLATFORM_CLASS_PATH, paths);
        delegate = fm;
      }
      return delegate;
    }

    @Override
    public void list(String packageName, Set<Kind> kinds, boolean recurse, List<JavaFileObject> out)
        throws IOException {
      for (JavaFileObject fo :
          delegate().list(StandardLocation.PLATFORM_CLASS_PATH, packageName, kinds, recurse)) {
        out.add(fo);
      }
    }

    @Override
    public @Nullable JavaFileObject getJavaFileForInput(String className, Kind kind)
        throws IOException {
      return delegate().getJavaFileForInput(StandardLocation.PLATFORM_CLASS_PATH, className, kind);
    }

    @Override
    public @Nullable FileObject getFileForInput(String packageName, String relativeName)
        throws IOException {
      return delegate()
          .getFileForInput(StandardLocation.PLATFORM_CLASS_PATH, packageName, relativeName);
    }

    @Override
    public void close() throws IOException {
      if (delegate != null) {
        delegate.close();
        delegate = null;
      }
    }
  }
}
