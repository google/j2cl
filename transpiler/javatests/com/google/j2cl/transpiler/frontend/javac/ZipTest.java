/*
 * Copyright 2017 Google Inc. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.j2cl.transpiler.frontend.javac;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableMap;
import com.google.common.hash.Hashing;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

// J2CL: Branched from Turbine's com.google.turbine.zip.ZipTest
// (//third_party/java_src/turbine/javatests/com/google/turbine/zip/ZipTest.java). Keep in sync
// when picking up upstream fixes.

/// [Zip]Test
@RunWith(JUnit4.class)
public class ZipTest {

  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void testEntries() throws IOException {
    testEntries(1000);
  }

  @Test
  public void zip64_testEntries() throws IOException {
    testEntries(70000);
  }

  @Test
  public void compression() throws IOException {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(path))) {
      for (int i = 0; i < 2; i++) {
        String name = "entry" + i;
        byte[] bytes = name.getBytes(UTF_8);
        jos.putNextEntry(new JarEntry(name));
        jos.write(bytes);
      }
    }
    assertThat(actual(path)).isEqualTo(expected(path));
  }

  private void testEntries(int entries) throws IOException {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(path))) {
      for (int i = 0; i < entries; i++) {
        String name = "entry" + i;
        byte[] bytes = name.getBytes(UTF_8);
        createEntry(jos, name, bytes);
      }
    }
    assertThat(actual(path)).isEqualTo(expected(path));
  }

  private static void createEntry(ZipOutputStream jos, String name, byte[] bytes)
      throws IOException {
    JarEntry je = new JarEntry(name);
    je.setMethod(JarEntry.STORED);
    je.setSize(bytes.length);
    je.setCrc(Hashing.crc32().hashBytes(bytes).padToLong());
    jos.putNextEntry(je);
    jos.write(bytes);
  }

  private static Map<String, Long> actual(Path path) throws IOException {
    Map<String, Long> result = new LinkedHashMap<>();
    for (Zip.Entry e : new Zip.ZipIterable(path)) {
      result.put(e.name(), Hashing.goodFastHash(128).hashBytes(e.data()).padToLong());
    }
    return result;
  }

  private static Map<String, Long> expected(Path path) throws IOException {
    Map<String, Long> result = new LinkedHashMap<>();
    try (JarFile jf = new JarFile(path.toFile())) {
      Enumeration<JarEntry> entries = jf.entries();
      while (entries.hasMoreElements()) {
        JarEntry je = entries.nextElement();
        result.put(
            je.getName(),
            Hashing.goodFastHash(128).hashBytes(jf.getInputStream(je).readAllBytes()).padToLong());
      }
    }
    return result;
  }

  @Test
  public void attributes() throws Exception {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    Files.delete(path);
    try (FileSystem fs =
        FileSystems.newFileSystem(
            URI.create("jar:" + path.toUri()), ImmutableMap.of("create", "true"))) {
      for (int i = 0; i < 3; i++) {
        String name = "entry" + i;
        byte[] bytes = name.getBytes(UTF_8);
        Path entry = fs.getPath(name);
        Files.write(entry, bytes);
        Files.setLastModifiedTime(entry, FileTime.fromMillis(0));
      }
    }
    assertThat(actual(path)).isEqualTo(expected(path));
  }

  @Test
  public void zipFileCommentsAreSupported() throws Exception {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    Files.delete(path);
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      createEntry(zos, "hello", "world".getBytes(UTF_8));
      zos.setComment("this is a comment");
    }
    assertThat(actual(path)).isEqualTo(expected(path));
  }

  @Test
  public void malformedComment() throws Exception {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    Files.delete(path);

    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      createEntry(zos, "hello", "world".getBytes(UTF_8));
      zos.setComment("this is a comment");
    }
    Files.writeString(path, "trailing garbage", StandardOpenOption.APPEND);

    ZipException e = assertThrows(ZipException.class, () -> actual(path));
    assertThat(e).hasMessageThat().isEqualTo("zip file comment length was 33, expected 17");
  }

  // Create a zip64 archive with an extensible data sector
  @Test
  public void zip64extension() throws IOException {

    ByteBuffer buf = ByteBuffer.allocate(1000);
    buf.order(ByteOrder.LITTLE_ENDIAN);

    // The jar has a single entry named 'hello', with the value 'world'
    byte[] name = "hello".getBytes(UTF_8);
    byte[] value = "world".getBytes(UTF_8);
    int crc = Hashing.crc32().hashBytes(value).asInt();

    int localHeaderPosition = buf.position();

    // local file header signature     4 bytes  (0x04034b50)
    buf.putInt((int) ZipFile.LOCSIG);
    // version needed to extract       2 bytes
    buf.putShort((short) 0);
    // general purpose bit flag        2 bytes
    buf.putShort((short) 0);
    // compression method              2 bytes
    buf.putShort((short) 0);
    // last mod file time              2 bytes
    buf.putShort((short) 0);
    // last mod file date              2 bytes
    buf.putShort((short) 0);
    // crc-32                          4 bytes
    buf.putInt(crc);
    // compressed size                 4 bytes
    buf.putInt(value.length);
    // uncompressed size               4 bytes
    buf.putInt(value.length);
    // file name length                2 bytes
    buf.putShort((short) name.length);
    // extra field length              2 bytes
    buf.putShort((short) 0);
    // file name (variable size)
    buf.put(name);
    // extra field (variable size)
    // file data
    buf.put(value);

    int centralDirectoryPosition = buf.position();

    // central file header signature   4 bytes  (0x02014b50)
    buf.putInt((int) ZipFile.CENSIG);
    // version made by                 2 bytes
    buf.putShort((short) 0);
    // version needed to extract       2 bytes
    buf.putShort((short) 0);
    // general purpose bit flag        2 bytes
    buf.putShort((short) 0);
    // compression method              2 bytes
    buf.putShort((short) 0);
    // last mod file time              2 bytes
    buf.putShort((short) 0);
    // last mod file date              2 bytes
    buf.putShort((short) 0);
    // crc-32                          4 bytes
    buf.putInt(crc);
    // compressed size                 4 bytes
    buf.putInt(value.length);
    // uncompressed size               4 bytes
    buf.putInt(value.length);
    // file name length                2 bytes
    buf.putShort((short) name.length);
    // extra field length              2 bytes
    buf.putShort((short) 0);
    // file comment length             2 bytes
    buf.putShort((short) 0);
    // disk number start               2 bytes
    buf.putShort((short) 0);
    // internal file attributes        2 bytes
    buf.putShort((short) 0);
    // external file attributes        4 bytes
    buf.putInt(0);
    // relative offset of local header 4 bytes
    buf.putInt(localHeaderPosition);
    // file name (variable size)
    buf.put(name);

    int centralDirectorySize = buf.position() - centralDirectoryPosition;
    int zip64eocdPosition = buf.position();

    // zip64 end of central dir
    // signature                       4 bytes  (0x06064b50)
    buf.putInt(Zip.ZIP64_ENDSIG);
    // size of zip64 end of central
    // directory record                8 bytes
    buf.putLong(Zip.ZIP64_ENDSIZ + 5);
    // version made by                 2 bytes
    buf.putShort((short) 0);
    // version needed to extract       2 bytes
    buf.putShort((short) 0);
    // number of this disk             4 bytes
    buf.putInt(0);
    // number of the disk with the
    // start of the central directory  4 bytes
    buf.putInt(0);
    // total number of entries in the
    // central directory on this disk  8 bytes
    buf.putLong(1);
    // total number of entries in the
    // central directory               8 bytes
    buf.putLong(1);
    // size of the central directory   8 bytes
    buf.putLong(centralDirectorySize);
    // offset of start of central
    // directory with respect to
    // offset of start of central
    // the starting disk number        8 bytes
    buf.putLong(centralDirectoryPosition);
    // zip64 extensible data sector    (variable size)
    buf.put((byte) 3);
    buf.putInt(42);

    // zip64 end of central dir locator
    // signature                       4 bytes  (0x07064b50)
    buf.putInt(Zip.ZIP64_LOCSIG);
    // number of the disk with the
    // start of the zip64 end of
    // central directory               4 bytes
    buf.putInt(0);
    // relative offset of the zip64
    // end of central directory record 8 bytes
    buf.putLong(zip64eocdPosition);
    // total number of disks           4 bytes
    buf.putInt(0);

    // end of central dir signature    4 bytes  (0x06054b50)
    buf.putInt((int) ZipFile.ENDSIG);
    // number of this disk             2 bytes
    buf.putShort((short) 0);
    // number of the disk with the
    // start of the central directory  2 bytes
    buf.putShort((short) 0);
    // total number of entries in the
    // central directory on this disk  2 bytes
    buf.putShort((short) 1);
    // total number of entries in
    // the central directory           2 bytes
    buf.putShort((short) Zip.ZIP64_MAGICCOUNT);
    // size of the central directory   4 bytes
    buf.putInt(centralDirectorySize);
    // offset of start of central
    // directory with respect to
    // the starting disk number        4 bytes
    buf.putInt(centralDirectoryPosition);
    //         .ZIP file comment length        2 bytes
    buf.putShort((short) 0);
    //         .ZIP file comment       (variable size)

    byte[] bytes = new byte[buf.position()];
    buf.rewind();
    buf.get(bytes);
    Path path = temporaryFolder.newFile("test.jar").toPath();
    Files.write(path, bytes);
    assertThat(actual(path)).isEqualTo(expected(path));
    assertForEachEntryMatchesIterator(path);
  }

  private static void assertForEachEntryMatchesIterator(Path path) throws IOException {
    List<String> expectedNames = new ArrayList<>();
    Map<String, byte[]> expectedData = new LinkedHashMap<>();
    try (Zip.ZipIterable zip = new Zip.ZipIterable(path)) {
      for (Zip.Entry e : zip) {
        expectedNames.add(e.name());
        expectedData.put(e.name(), e.data());
      }
    }
    Zip.CentralDirectory cd;
    try (FileChannel chan = FileChannel.open(path, StandardOpenOption.READ)) {
      cd = Zip.CentralDirectory.read(path, chan);
    }
    List<String> rawNames = new ArrayList<>();
    List<String> entryNames = new ArrayList<>();
    Map<String, byte[]> actualData = new LinkedHashMap<>();
    try (FileChannel chan = FileChannel.open(path, StandardOpenOption.READ)) {
      cd.forEachEntry((cdindex, buf, offset, length) -> {
        String rawName = new String(buf, offset, length, UTF_8);
        rawNames.add(rawName);
        entryNames.add(cd.entryName(cdindex));
        try {
          actualData.put(rawName, cd.readEntry(chan, cdindex));
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      });
    }
    assertThat(rawNames).containsExactlyElementsIn(expectedNames).inOrder();
    assertThat(entryNames).containsExactlyElementsIn(expectedNames).inOrder();
    for (Map.Entry<String, byte[]> e : expectedData.entrySet()) {
      assertThat(actualData.get(e.getKey())).isEqualTo(e.getValue());
    }
  }

  private static void writeEntryWithMetadata(
      ZipOutputStream zos, String name, byte[] data, byte[] extra, String comment)
      throws IOException {
    ZipEntry entry = new ZipEntry(name);
    if (extra.length > 0) {
      entry.setExtra(extra);
    }
    if (!comment.isEmpty()) {
      entry.setComment(comment);
    }
    zos.putNextEntry(entry);
    zos.write(data);
    zos.closeEntry();
  }

  @Test
  public void forEachEntry_commentsExtraFieldsAndZipComment() throws IOException {
    Path path = temporaryFolder.newFile("metadata-heap.jar").toPath();
    // Custom extra field block: 2-byte header ID (0x5555), 2-byte data size (3), 3-byte payload.
    byte[] extra7 = new byte[] {0x55, 0x55, 3, 0, 1, 2, 3};
    byte[] extra10 = new byte[] {0x66, 0x66, 6, 0, 9, 8, 7, 6, 5, 4};
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      writeEntryWithMetadata(
          zos, "a/CommentOnly.class", "c1".getBytes(UTF_8), new byte[0], "entry comment one");
      writeEntryWithMetadata(zos, "a/ExtraOnly.class", "c2".getBytes(UTF_8), extra7, "");
      writeEntryWithMetadata(
          zos, "b/Both.class", "c3".getBytes(UTF_8), extra10, "both extra and comment");
      writeEntryWithMetadata(zos, "b/Plain.class", "c4".getBytes(UTF_8), new byte[0], "");
      writeEntryWithMetadata(
          zos, "p/\u00e9/NonAscii.class", "c5".getBytes(UTF_8), extra7, "non-ascii \u00fc");
      zos.setComment("zip-level comment");
    }
    // Keep the central directory well below MMAP_THRESHOLD (64 KiB) to exercise the heap branch.
    assertThat(Files.size(path)).isLessThan(64 * 1024L);
    assertForEachEntryMatchesIterator(path);
  }

  @Test
  public void forEachEntry_mappedCentralDirectory() throws IOException {
    Path path = temporaryFolder.newFile("metadata-mapped.jar").toPath();
    byte[] extra = new byte[] {0x55, 0x55, 4, 0, 1, 2, 3, 4};
    int entryCount = 1200;
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      for (int i = 0; i < entryCount; i++) {
        String name = String.format("pkg%02d/Class%04d.class", i % 20, i);
        byte[] data = ("payload-" + i).getBytes(UTF_8);
        String comment = i % 2 == 0 ? "comment-" + i : "";
        writeEntryWithMetadata(zos, name, data, i % 3 == 0 ? extra : new byte[0], comment);
      }
      zos.setComment("mapped archive comment");
    }
    // Each CEN header is >= 46 + 21 = 67 bytes, so 1200 entries exceed MMAP_THRESHOLD (64 KiB).
    assertThat(Files.size(path)).isGreaterThan(64 * 1024L);
    assertForEachEntryMatchesIterator(path);
  }

  @Test
  public void forEachEntry_truncatedNameThrows() throws IOException {
    Path path = temporaryFolder.newFile("truncated-name.jar").toPath();
    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      createEntry(zos, "hello", "world".getBytes(UTF_8));
    }
    byte[] bytes = Files.readAllBytes(path);
    int cen = -1;
    for (int i = bytes.length - 4; i >= 0; i--) {
      if (bytes[i] == 'P' && bytes[i + 1] == 'K' && bytes[i + 2] == 1 && bytes[i + 3] == 2) {
        cen = i;
        break;
      }
    }
    assertThat(cen).isAtLeast(0);
    // Inflate CENNAM past the end of the central directory.
    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putChar(cen + Zip.CENNAM, (char) 0x0400);
    Files.write(path, bytes);
    Zip.CentralDirectory cd;
    try (FileChannel chan = FileChannel.open(path, StandardOpenOption.READ)) {
      cd = Zip.CentralDirectory.read(path, chan);
    }
    // J2CL: forEachEntry reports malformed central directories as ZipException.
    assertThrows(ZipException.class, () -> cd.forEachEntry((cdindex, buf, offset, length) -> {}));
  }

  @Test
  public void zip64Offset() throws Exception {
    Path path = temporaryFolder.newFile("test.jar").toPath();
    Files.delete(path);

    try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(path))) {
      byte[] gb = new byte[1 << 30];
      for (int i = 1; i <= 5; i++) {
        createEntry(zos, "entry" + i, gb);
      }
    }

    List<String> names = new ArrayList<>();
    Iterator<Zip.Entry> it = new Zip.ZipIterable(path).iterator();
    Zip.Entry entry = null;
    while (it.hasNext()) {
      entry = it.next();
      names.add(entry.name());
    }
    Zip.Entry lastEntry = entry;

    assertThat(names).containsExactly("entry1", "entry2", "entry3", "entry4", "entry5").inOrder();
    AssertionError e = assertThrows(AssertionError.class, lastEntry::data);
    assertThat(e)
        .hasMessageThat()
        .contains("entry5 requires missing zip64 support, please file a bug");
  }

  @Test
  public void zipIterable_invalidFileClosesChannel() throws IOException {
    Path bad = temporaryFolder.newFile("invalid.jar").toPath();
    Files.writeString(bad, "not a zip");
    assertThrows(ZipException.class, () -> new Zip.ZipIterable(bad));
    TestFds.assertOpenFdsUnder(temporaryFolder.getRoot().toPath(), 0);
  }
}
