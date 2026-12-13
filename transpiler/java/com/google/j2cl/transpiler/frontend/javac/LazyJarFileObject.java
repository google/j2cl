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

import com.sun.tools.javac.file.BaseFileManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Objects;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.tools.JavaFileObject;
import org.jspecify.annotations.Nullable;

/**
 * A read-only {@link JavaFileObject} backed by a {@link Zip.CentralDirectory} entry and read on
 * demand through a shared {@link FileChannelPool}.
 */
final class LazyJarFileObject implements JavaFileObject {

  private final BaseFileManager fileManager;
  private final FileChannelPool channelPool;
  private final Zip.CentralDirectory cd;
  private final int cdindex;
  private final String entryName;
  private final Kind kind;
  private @Nullable URI uri;

  LazyJarFileObject(
      BaseFileManager fileManager,
      FileChannelPool channelPool,
      Zip.CentralDirectory cd,
      int cdindex) {
    this.fileManager = fileManager;
    this.channelPool = channelPool;
    this.cd = cd;
    this.cdindex = cdindex;
    this.entryName = cd.entryName(cdindex);
    this.kind = BaseFileManager.getKind(entryName);
  }

  Path jarPath() {
    return cd.path();
  }

  String entryName() {
    return entryName;
  }

  String inferBinaryName() {
    int dot = entryName.lastIndexOf('.');
    return (dot >= 0 ? entryName.substring(0, dot) : entryName).replace('/', '.');
  }

  private byte[] readBytes() throws IOException {
    return channelPool.read(cd.path(), cd.fileSize(), chan -> cd.readEntry(chan, cdindex));
  }

  // toUri() and getName() deliberately mirror JavacFileManager's JarFileObject format
  // ("jar:<uri>!/<entry>" and "<jar>(/<entry>)") so diagnostics and string-keyed callers stay
  // unchanged.
  @Override
  public URI toUri() {
    if (uri == null) {
      try {
        String encodedEntry = new URI(null, null, "/" + entryName, null).getRawPath();
        uri = URI.create("jar:" + cd.path().toUri() + "!" + encodedEntry);
      } catch (URISyntaxException e) {
        throw new IllegalStateException(e);
      }
    }
    return uri;
  }

  @Override
  public String getName() {
    return cd.path() + "(/" + entryName + ")";
  }

  @Override
  public InputStream openInputStream() throws IOException {
    return new ByteArrayInputStream(readBytes());
  }

  @Override
  public OutputStream openOutputStream() {
    throw new UnsupportedOperationException();
  }

  @Override
  public Reader openReader(boolean ignoreEncodingErrors) throws IOException {
    return new InputStreamReader(
        openInputStream(),
        fileManager.getDecoder(fileManager.getEncodingName(), ignoreEncodingErrors));
  }

  @Override
  public CharSequence getCharContent(boolean ignoreEncodingErrors) throws IOException {
    // Match PathFileObject.getCharContent() so any IllegalCharForEncoding diagnostic is attributed
    // to this file object rather than whatever source was last active on the log.
    JavaFileObject prev = fileManager.log.useSource(this);
    try {
      return fileManager.decode(ByteBuffer.wrap(readBytes()), ignoreEncodingErrors);
    } finally {
      fileManager.log.useSource(prev);
    }
  }

  @Override
  public Writer openWriter() {
    throw new UnsupportedOperationException();
  }

  @Override
  public long getLastModified() {
    // Per FileObject.getLastModified(), 0L indicates timestamps are not supported. JavacParser
    // restricts ClassFinder to CLASS-only package lookups, so it never compares .class vs .java
    // timestamps (-Xprefer:newer).
    return 0L;
  }

  @Override
  public boolean delete() {
    return false;
  }

  @Override
  public Kind getKind() {
    return kind;
  }

  @Override
  public boolean isNameCompatible(String simpleName, Kind kind) {
    if (this.kind != kind) {
      return false;
    }
    int lastSlash = entryName.lastIndexOf('/');
    String fileName = lastSlash < 0 ? entryName : entryName.substring(lastSlash + 1);
    return fileName.equals(simpleName + kind.extension);
  }

  @Override
  public @Nullable NestingKind getNestingKind() {
    return null;
  }

  @Override
  public @Nullable Modifier getAccessLevel() {
    return null;
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    return obj instanceof LazyJarFileObject other
        && cd.path().equals(other.cd.path())
        && entryName.equals(other.entryName);
  }

  @Override
  public int hashCode() {
    return Objects.hash(cd.path(), entryName);
  }

  @Override
  public String toString() {
    return getName();
  }
}
