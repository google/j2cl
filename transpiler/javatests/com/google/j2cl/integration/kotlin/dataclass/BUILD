load(
    "//transpiler/javatests/com/google/j2cl/integration:integration_test.bzl",
    "integration_library",
    "integration_test",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

integration_library(
    name = "supertype-in-other-library",
    srcs = ["SuperTypeInOtherLibrary.kt"],
    enable_kt = False,
    enable_wasm = False,
)

integration_test(
    srcs = ["Main.kt"],
    deps = [":supertype-in-other-library"],
)
