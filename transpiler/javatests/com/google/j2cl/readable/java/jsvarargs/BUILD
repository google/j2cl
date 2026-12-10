load(
    "//transpiler/javatests/com/google/j2cl/readable:readable_example.bzl",
    "readable_example",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

readable_example(
    srcs = glob([
        "*.java",
        "native_sources/*.js",
    ]),
    build_kt_native_readables = False,  # JS varargs doesn't apply to J2KT native.
    generate_wasm_custom_descriptors_jsinterop_readables = True,
    generate_wasm_imports = True,
    deps = ["//third_party:jsinterop-annotations-j2cl"],
)
