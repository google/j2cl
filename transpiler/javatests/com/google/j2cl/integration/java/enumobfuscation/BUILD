load(
    "//transpiler/javatests/com/google/j2cl/integration:integration_test.bzl",
    "integration_test",
)

package(
    default_applicable_licenses = ["//:j2cl_license"],
    licenses = ["reciprocal"],
)

integration_test(
    srcs = glob(["*.java"]),
    defs = [
        # TODO(cromwellian): investigate why JSCompiler doesn't preserve original name before ReplaceStrings sees it
        # This version is for the :optimized_js target
        "--replace_strings=module$exports$nativebootstrap$Util$impl.$makeEnumName(?):!enumobfuscation/Main$Foo.impl.java.js",
        # This version is for the :compiled_test target
        "--replace_strings=$Util.$makeEnumName(?):!enumobfuscation/Main$Foo.impl.java.js",
    ],
    # String replacement does not occur in uncompiled_test
    disable_uncompiled_test = True,
    # Enum obfuscation is only applicable for JS output.
    enable_jvm_test = False,
    # Enum obfuscation is only applicable for JS output.
    enable_kt_native = False,
    # Enum obfuscation is only applicable for JS output.
    enable_wasm = False,
    tags = ["manual"],
)
