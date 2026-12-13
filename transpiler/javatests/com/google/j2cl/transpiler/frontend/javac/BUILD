load("@rules_java//java:defs.bzl", "java_library", "java_test")

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

java_library(
    name = "test_fds",
    testonly = True,
    srcs = ["TestFds.java"],
    deps = [
        "//third_party:truth",
    ],
)

java_test(
    name = "FastClassPathFileManagerTest",
    srcs = ["FastClassPathFileManagerTest.java"],
    add_exports = [
        "jdk.compiler/com.sun.tools.javac.file",
        "jdk.compiler/com.sun.tools.javac.main",
        "jdk.compiler/com.sun.tools.javac.util",
    ],
    deps = [
        ":test_fds",
        "//third_party:guava",
        "//third_party:junit",
        "//third_party:truth",
        "//transpiler/java/com/google/j2cl/transpiler/frontend/javac",
    ],
)

java_test(
    name = "FileChannelPoolTest",
    srcs = ["FileChannelPoolTest.java"],
    deps = [
        "//third_party:junit",
        "//third_party:truth",
        "//transpiler/java/com/google/j2cl/transpiler/frontend/javac",
    ],
)

java_test(
    name = "ZipTest",
    srcs = ["ZipTest.java"],
    deps = [
        ":test_fds",
        "//third_party:guava",
        "//third_party:junit",
        "//third_party:truth",
        "//transpiler/java/com/google/j2cl/transpiler/frontend/javac",
    ],
)
