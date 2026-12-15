/*
 * Copyright 2023 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package javaemul.internal;

/** Utility methods for operating with Strings. */
public final class StringUtil {

  public static boolean isBlank(String str) {
    return countLeadingWhitespace(str) == str.length();
  }

  // Note: The scanning loops below test for whitespace in the loop body instead of in the loop
  // condition (`while (i < length && Character.isWhitespace(...))`), as V8 optimizes the latter
  // loop shape poorly in J2Wasm (long scans run 2-3x slower).
  public static int countLeadingWhitespace(String str) {
    int length = str.length();
    int i = 0;
    while (i < length) {
      if (!Character.isWhitespace(str.charAt(i))) {
        break;
      }
      i++;
    }
    return i;
  }

  public static String strip(String str) {
    int length = str.length();
    int start = countLeadingWhitespace(str);
    int end = length;
    while (end > start) {
      if (!Character.isWhitespace(str.charAt(end - 1))) {
        break;
      }
      end--;
    }
    return start > 0 || end < length ? str.substring(start, end) : str;
  }

  public static String stripLeading(String str) {
    int start = countLeadingWhitespace(str);
    return start > 0 ? str.substring(start) : str;
  }

  public static String stripTrailing(String str) {
    int length = str.length();
    int end = length;
    while (end > 0) {
      if (!Character.isWhitespace(str.charAt(end - 1))) {
        break;
      }
      end--;
    }
    return end < length ? str.substring(0, end) : str;
  }

  public static String replace(String str, char from, char to, boolean ignoreCase) {
    return nativeReplace(str, escapeForRegExpSearch(from), to, /* replaceAll= */ true, ignoreCase);
  }

  public static String replace(String str, String from, String to, boolean ignoreCase) {
    // Implementation note: This uses a regex replacement instead of
    // a string literal replacement because Safari does not
    // follow the spec for "$$" in the replacement string: it
    // will insert a literal "$$". IE and Firefox, meanwhile,
    // treat "$$" as "$".

    return nativeReplace(
        str,
        escapeForRegExpSearch(from),
        escapeForRegExpSearch(to),
        /* replaceAll= */ true,
        ignoreCase);
  }

  /**
   * Regular expressions vary from the standard implementation. The <code>regex</code> parameter is
   * interpreted by JavaScript as a JavaScript regular expression. For consistency, use only the
   * subset of regular expression syntax common to both Java and JavaScript.
   *
   * <p>TODO(jat): properly handle Java regex syntax
   */
  public static String replaceAll(String str, String regex, String replace, boolean ignoreCase) {
    return nativeReplace(str, regex, replace, /* replaceAll= */ true, ignoreCase);
  }

  /**
   * Regular expressions vary from the standard implementation. The <code>regex</code> parameter is
   * interpreted by JavaScript as a JavaScript regular expression. For consistency, use only the
   * subset of regular expression syntax common to both Java and JavaScript.
   *
   * <p>TODO(jat): properly handle Java regex syntax
   */
  public static String replaceFirst(String str, String regex, String replace, boolean ignoreCase) {
    return nativeReplace(str, regex, replace, /* replaceAll= */ false, ignoreCase);
  }

  /** Replaces the first instance of the literal match with the literal replacement. */
  public static String replaceFirstLiteral(String str, char from, char to, boolean ignoreCase) {
    return nativeReplace(str, escapeForRegExpSearch(from), to, /* replaceAll= */ false, ignoreCase);
  }

  /** Replaces the first instance of the literal match with the literal replacement. */
  public static String replaceFirstLiteral(String str, String from, String to, boolean ignoreCase) {
    return nativeReplace(
        str,
        escapeForRegExpSearch(from),
        escapeForRegExpReplacement(to),
        /* replaceAll= */ false,
        ignoreCase);
  }

  private static String nativeReplace(
      String str, String regex, String replace, boolean replaceAll, boolean ignoreCase) {
    String flags = (replaceAll ? "g" : "") + (ignoreCase ? "i" : "");
    return str.nativeReplace(new NativeRegExp(regex, flags), translateReplaceString(replace));
  }

  private static String nativeReplace(
      String str, String regex, char replace, boolean replaceAll, boolean ignoreCase) {
    String flags = (replaceAll ? "g" : "") + (ignoreCase ? "i" : "");
    return str.nativeReplace(new NativeRegExp(regex, flags), replace);
  }

  /**
   * This method converts Java-escaped dollar signs "\$" into JavaScript-escaped dollar signs "$$",
   * and removes all other lone backslashes, which serve as escapes in Java but are passed through
   * literally in JavaScript.
   */
  private static String translateReplaceString(String replaceStr) {
    int pos = 0;
    while (0 <= (pos = replaceStr.indexOf("\\", pos))) {
      if (replaceStr.charAt(pos + 1) == '$') {
        replaceStr = replaceStr.substring(0, pos) + "$" + replaceStr.substring(++pos);
      } else {
        replaceStr = replaceStr.substring(0, pos) + replaceStr.substring(++pos);
      }
    }
    return replaceStr;
  }

  private static String escapeForRegExpSearch(char c) {
    // Translate 'from' into unicode escape sequence (\\u and a four-digit hexadecimal number).
    // Escape sequence replacement is used instead of a string literal replacement
    // in order to escape regexp special characters (e.g. '.').
    String hex = Integer.toHexString(c);
    return "\\u" + "0000".substring(hex.length()) + hex;
  }

  /** Escapes the given String such that it can be used in a RegExp search. */
  private static String escapeForRegExpSearch(String str) {
    return str.replaceAll("([/\\\\\\.\\*\\+\\?\\|\\(\\)\\[\\]\\{\\}$^])", "\\\\$1");
  }

  /** Escapes the given String such that it can be used in a RegExp replacement. */
  private static String escapeForRegExpReplacement(String str) {
    // Escape $ since it is for match backrefs and \ since it is used to escape $.
    return str.replaceAll("\\\\", "\\\\\\\\").replaceAll("\\$", "\\\\$");
  }

  private StringUtil() {}
}
