"""j2wasm_application build macro

Takes Java source, translates it into Wasm.
This is an experimental tool and should not be used.
"""

load(":j2cl_common.bzl", "get_bootclasspath", "get_java_toolchain", "get_jdk_system")
load(":j2cl_js_common.bzl", "J2CL_JS_TOOLCHAIN_ATTRS", "j2cl_js_provider")
load(":j2wasm_common.bzl", "J2WASM_FEATURE_SET", "J2WASM_TOOLCHAIN_ATTRS", "j2wasm_common")
load(":provider.bzl", "J2clInfo", "J2wasmInfo")

visibility(["//build_defs/..."])

# Template for the generated JS imports file.
# The `getImports` function referenced by `instantiateStreaming` is defined by the Wasm backend.
_JS_IMPORTS_TEMPLATE = """// GENERATED CODE.
goog.module("%MODULE_NAME%.j2wasm");

%IMPORTS%

const jsConstructors = {};
const options = { "builtins": ["js-string", "js-prototypes"] , "importedStringConstants": "'"'"'" }

/**
 * Instantiates the web assembly module. This is the recommended way to load & instantate
 * Wasm module.
 *
 * @param {string|!Response|!Promise<!Response>} urlOrResponse
 * @return {!Promise<!WebAssembly.Instance>}
 * @suppress {checkTypes} Externs are missing options parameter (phase 2)
 */
async function instantiateStreaming(urlOrResponse) {
  const response = typeof urlOrResponse == "string" ? fetch(urlOrResponse) : urlOrResponse;
  // Must set j2wasmJsConstructors before instantiating because it is read by the start function.
  globalThis.j2wasmJsConstructors = jsConstructors;
  const {instance} = await WebAssembly.instantiateStreaming(response, getImports(), options);
  return instance;
}

/**
 * @param {string|!Response|!Promise<!Response>} urlOrResponse
 * @return {!Promise<!WebAssembly.Module>}
 * @suppress {checkTypes} Externs are missing options parameter (phase 2)
 */
async function compileStreaming(urlOrResponse) {
  const response =
      typeof urlOrResponse == "string" ? fetch(urlOrResponse) : urlOrResponse;
  return WebAssembly.compileStreaming(response, options);
}

/**
 * @param {!BufferSource} moduleBuffer
 * @return {!Promise<!WebAssembly.Module>}
 * @suppress {checkTypes} Externs are missing options parameter (phase 2)
 */
async function compile(moduleBuffer) {
  return WebAssembly.compile(moduleBuffer, options);
}

/**
 * @param {!WebAssembly.Module} module
 * @return {!Promise<!WebAssembly.Instance>}
 * @suppress {checkTypes} Externs are missing overloads for WebAssembly.instantiate.
 */
async function instantiate(module) {
  // Must set j2wasmJsConstructors before instantiating because it is read by the start function.
  globalThis.j2wasmJsConstructors = jsConstructors;
  const instance = await WebAssembly.instantiate(module, getImports());
  return instance;
}

/**
 * Instantiates a web assembly module passing the necessary imports and any
 * additional import the user might need to provide for their application.
 *
 * Use of this function is discouraged. Many browsers require when calling the
 * WebAssembly constructor that the number of bytes of the module is under a
 * small threshold, mandating the async functions for all non-trivial apps. This
 * function can be used in other contexts, such as the D8 command line.
 *
 * @param {!BufferSource} moduleBuffer
 * @return {!WebAssembly.Instance}
 * @suppress {checkTypes} Externs are missing options parameter (phase 2)
 */
function instantiateBlocking(moduleBuffer) {
  const module = new WebAssembly.Module(moduleBuffer, options);
  // Must set j2wasmJsConstructors before instantiating because it is read by the start function.
  globalThis.j2wasmJsConstructors = jsConstructors;
  const instance = new WebAssembly.Instance(module, getImports());
  return instance;
}

exports = {compile, compileStreaming, instantiate, instantiateStreaming, instantiateBlocking};
"""

def _impl_j2wasm_application(ctx):
    feature_set = ctx.attr.feature_set
    if feature_set == J2WASM_FEATURE_SET.UNSPECIFIED:
        feature_set = j2wasm_common.get_build_setting_feature_set(ctx)

    return _j2wasm_application_impl(
        ctx,
        feature_set,
        [d[J2wasmInfo]._private_.feature_set_map[feature_set] for d in ctx.attr.deps],
    )

def _impl_j2wasm_application_with_j2cl_jsinterop(ctx):
    if ctx.attr.feature_set != J2WASM_FEATURE_SET.UNSPECIFIED:
        fail("Changing feature_set unsupported with experimental_emulate_j2cl_jsinterop")

    return _j2wasm_application_impl(
        ctx,
        J2WASM_FEATURE_SET.CUSTOM_DESCRIPTORS_JSINTEROP,
        [d[J2clInfo] for d in ctx.attr.deps],
    )

def _j2wasm_application_impl(ctx, feature_set, deps):
    classpath = _get_all_classjars(deps).to_list()
    jdk_system = get_jdk_system(get_java_toolchain(ctx), [])

    # Create a module for exports.
    exports_module_output = ctx.actions.declare_directory(ctx.label.name + ".exports")
    exporter_args = ctx.actions.args()
    exporter_args.use_param_file("@%s", use_always = True)
    exporter_args.set_param_file_format("multiline")
    exporter_args.add_joined("-classpath", classpath, join_with = ctx.configuration.host_path_separator)
    exporter_args.add_all("-system", jdk_system, expand_directories = False)
    exporter_args.add("-output", exports_module_output.path)
    exporter_args.add_all(ctx.attr.entry_points, before_each = "-entryPointPattern")
    ctx.actions.run(
        progress_message = "Generating Wasm Exports %s" % ctx.label,
        inputs = classpath + jdk_system,
        outputs = [exports_module_output],
        executable = ctx.executable._export_generator,
        arguments = [exporter_args],
        env = dict(LANG = "en_US.UTF-8"),
        execution_requirements = {"supports-workers": "1"},
        mnemonic = "J2wasmApp",
    )

    module_outputs = _get_transitive_modules(deps).to_list()
    all_modules = module_outputs + [exports_module_output]
    bundler_classpath = get_bootclasspath(ctx).to_list()

    # Bundle the module outputs.
    bundler_args = ctx.actions.args()
    bundler_args.use_param_file("@%s", use_always = True)
    bundler_args.set_param_file_format("multiline")
    bundler_args.add_all(all_modules, expand_directories = False)
    bundler_args.add_joined("-classpath", bundler_classpath, join_with = ctx.configuration.host_path_separator)
    bundler_args.add_all("-system", jdk_system, expand_directories = False)
    bundler_args.add_all(ctx.attr.defines, before_each = "-define")
    bundler_args.add("-output", ctx.outputs.wat)
    bundler_args.add("-jsimports", ctx.outputs.jsimports)
    if feature_set == J2WASM_FEATURE_SET.CUSTOM_DESCRIPTORS_JSINTEROP:
        bundler_args.add("-experimentalEnableWasmCustomDescriptorsJsInterop")
    ctx.actions.run(
        progress_message = "Bundling modules for Wasm %s" % ctx.label,
        # Note that all_modules also contains some files that are not
        # actually needed by the bundler, e.g. namemaps; that increases
        # the total size of the inputs to the bundler.
        inputs = all_modules + bundler_classpath + jdk_system,
        outputs = [ctx.outputs.wat, ctx.outputs.jsimports],
        executable = ctx.executable._bundler,
        arguments = [bundler_args],
        env = dict(LANG = "en_US.UTF-8"),
        execution_requirements = {"supports-workers": "1"},
        mnemonic = "J2wasmApp",
    )

    transpile_out = ctx.actions.declare_directory(ctx.label.name + "_out")
    ctx.actions.run_shell(
        inputs = all_modules,
        outputs = [transpile_out],
        command = "mkdir -p %s && cat %s > %s/name.map" % (
            transpile_out.path,
            " ".join([m.path + "/name.map" for m in all_modules]),
            transpile_out.path,
        ),
        mnemonic = "J2wasmApp",
    )

    source_map_base_url = ctx.attr.source_map_base_url or "."

    input = ctx.outputs.wat
    input_source_map = None
    binaryen_symbolmap = ctx.actions.declare_file(ctx.label.name + ".binaryen.symbolmap")
    stages = _extract_stages(ctx.attr.binaryen_args)
    current_stage = 0
    for stage_args in stages:
        current_stage += 1

        args = ctx.actions.args()
        args.add("--enable-exception-handling")
        args.add("--enable-gc")
        args.add("--enable-reference-types")
        args.add("--enable-sign-ext")
        args.add("--enable-strings")
        args.add("--enable-nontrapping-float-to-int")
        args.add("--enable-bulk-memory")
        args.add("--enable-multivalue")
        args.add("--closed-world")
        args.add("--traps-never-happen")
        if feature_set in [
            J2WASM_FEATURE_SET.CUSTOM_DESCRIPTORS,
            J2WASM_FEATURE_SET.CUSTOM_DESCRIPTORS_JSINTEROP,
        ]:
            args.add("--enable-custom-descriptors")
        args.add_all(stage_args)

        inputs = []
        outputs = []

        if current_stage == len(stages):
            # last stage
            output = ctx.outputs.wasm
            output_source_map = ctx.outputs.srcmap

            # Add the extra flags that are only needed in for the final run.
            args.add("--output-source-map-url", source_map_base_url + "/" + ctx.outputs.srcmap.basename)

            # SymbolMap flag must be after optimization passes to get the final symbol names.
            args.add("--symbolmap=" + binaryen_symbolmap.path)
            outputs.append(binaryen_symbolmap)

            # Always keep the embedded debug information if explicitly asked by user.
            if ctx.attr.enable_debug_info or ctx.var.get("J2CL_APP_STYLE", "") == "PRETTY":
                args.add("--debuginfo")
        else:
            output = ctx.actions.declare_file(ctx.label.name + "_intermediate_%s.wasm" % current_stage)
            output_source_map = ctx.actions.declare_file(ctx.label.name + "_intermediate_%s_map" % current_stage)

            # Maintain debug information in intermediate stages.
            args.add("--debuginfo")

            # Inform Binaryen that subsequent `wasm-opt` stages will run to avoid final stage only
            # optimizations (like merging identical functions that only differ in annotations, which
            # would inhibit optimizations in later stages).
            args.add("--expect-later-toolchain-opts")

        args.add("-o", output)
        outputs.append(output)
        args.add("--output-source-map", output_source_map)
        outputs.append(output_source_map)

        if input_source_map:
            args.add("--input-source-map", input_source_map)
            inputs.append(input_source_map)
        args.add(input)
        inputs.append(input)

        ctx.actions.run(
            executable = ctx.executable._binaryen,
            arguments = [args],
            inputs = inputs,
            outputs = outputs,
            mnemonic = "J2wasmApp",
            progress_message = "Compiling to Wasm %s (stage %s)" % (ctx.label, current_stage),
            # Binaryen can leverage 4 cores with some amount of parallelism.
            execution_requirements = {"cpu:4": ""},
        )

        # Outputs of stage 'n' are now the inputs for stage 'n+1'
        input = output
        input_source_map = output_source_map

    _remap_symbol_map(ctx, transpile_out, binaryen_symbolmap)

    runfiles = [ctx.outputs.wasm, ctx.outputs.srcmap, ctx.outputs.symbolmap]

    # Provide the Java sources via symlinks in the runfiles.
    symlinks = {}

    # Compute the directory where the source map file will reside (relative to `runtime_root`).
    source_map_short_path_dir = ctx.outputs.srcmap.short_path.removesuffix(ctx.outputs.srcmap.basename)
    for module_output in module_outputs:
        # Add the module output to the runfiles.
        runfiles.append(module_output)

        # Rebase all source files relative to sourcemap
        module_sourcemap_relative_path = source_map_short_path_dir + module_output.short_path
        symlinks[module_sourcemap_relative_path] = module_output

    # Make the actual JS imports mapping file using the template.
    js_module = ctx.actions.declare_file(ctx.label.name + ".js")
    module_name = ctx.label.name.replace("-", "_")
    ctx.actions.run_shell(
        inputs = [ctx.outputs.jsimports],
        outputs = [js_module],
        command = "echo '%s' " % _JS_IMPORTS_TEMPLATE +
                  "| sed -e 's/%%MODULE_NAME%%/%s/g' " % module_name +
                  "| sed -e '/%%IMPORTS%%/r %s' -e '//d ' " % ctx.outputs.jsimports.path +
                  ">> %s" % js_module.path,
        mnemonic = "J2wasmApp",
    )

    # Build a JS provider exposing the JS imports mapping.
    js_info = j2cl_js_provider(
        ctx,
        srcs = [js_module],
        deps = [d._private_.js_info for d in deps],
    )

    return [
        js_info,
        DefaultInfo(
            files = depset([
                ctx.outputs.wat,
                ctx.outputs.wasm,
                ctx.outputs.srcmap,
                ctx.outputs.jsimports,
                ctx.outputs.symbolmap,
            ]),
            data_runfiles = ctx.runfiles(files = runfiles, symlinks = symlinks),
        ),
    ]

def _get_transitive_modules(j2cl_infos):
    return depset(transitive = [d._private_.transitive_modules for d in j2cl_infos], order = "postorder")

def _get_all_classjars(j2cl_infos):
    return depset(transitive = [d._private_.java_info.transitive_compile_time_jars for d in j2cl_infos])

_STAGE_SEPARATOR = "--NEW_STAGE--"

def _extract_stages(args):
    current_stage_args = []
    stages = [current_stage_args]
    for arg in args:
        if arg == _STAGE_SEPARATOR:
            current_stage_args = []
            stages.append(current_stage_args)
        else:
            current_stage_args.append(arg)
    return stages

def _remap_symbol_map(ctx, transpile_out, binaryen_symbolmap):
    ctx.actions.run_shell(
        inputs = [transpile_out, binaryen_symbolmap],
        outputs = [ctx.outputs.symbolmap],
        command =
            """awk 'BEGIN { FS = ":" } {
                from = $1;
                to = substr($0, length(from) + length(FS) + 1);
                if (from ~ /^[0-9]+$/) {
                    symbols[from] = to in mapping ? mapping[to] : to
                } else {
                    mapping[from] = to
                }
            } END {
                for (i in symbols) print i":"symbols[i]
            }' %s/name.map %s > %s""" % (transpile_out.path, binaryen_symbolmap.path, ctx.outputs.symbolmap.path),
        mnemonic = "J2wasmApp",
    )

_J2WASM_APP_ATTRS = {
    "deps": attr.label_list(providers = [J2wasmInfo]),
    "entry_points": attr.string_list(),
    "binaryen_args": attr.string_list(),
    "transpiler_args": attr.string_list(),
    "defines": attr.string_list(),
    "source_map_base_url": attr.string(),
    # TODO(b/296477606): Remove when symbol map file can be linked from the binary for debugging.
    "enable_debug_info": attr.bool(default = False),
    "feature_set": attr.string(default = J2WASM_FEATURE_SET.UNSPECIFIED),
    "_binaryen": attr.label(
        cfg = "exec",
        executable = True,
        default = Label(
            "//third_party:binaryen",
        ),
    ),
    "_bundler": attr.label(
        cfg = "exec",
        executable = True,
        default = Label(
            "//transpiler/java/com/google/j2cl/transpiler:BazelJ2wasmBundler",
        ),
    ),
    "_export_generator": attr.label(
        cfg = "exec",
        executable = True,
        default = Label(
            "//transpiler/java/com/google/j2cl/transpiler:BazelJ2wasmExportGenerator",
        ),
    ),
}
_J2WASM_APP_ATTRS.update(J2CL_JS_TOOLCHAIN_ATTRS)
_J2WASM_APP_ATTRS.update(J2WASM_TOOLCHAIN_ATTRS)

_J2WASM_APP_OUTPUTS = {
    "wat": "%{name}.wat",
    "wasm": "%{name}.wasm",
    "srcmap": "%{name}.wasm.map",
    "jsimports": "%{name}.imports.js.txt",
    "symbolmap": "%{name}.symbols",
}

_j2wasm_application = rule(
    implementation = _impl_j2wasm_application,
    attrs = _J2WASM_APP_ATTRS,
    fragments = ["js"],
    outputs = _J2WASM_APP_OUTPUTS,
)

# Configures the application (and transitively its deps) with experimental_emulate_j2wasm enabled
# so that j2cl_library deps are transpiled to Wasm.
_emulate_j2wasm_transition = transition(
    implementation = lambda *_: {
        "//build_defs/internal_do_not_use:experimental_emulate_j2wasm": True,
        # There is currently no Kotlin -> Wasm pipeline, so we much disable J2KT when j2cl_library
        # targets are used in a J2Wasm app.
        "//:j2kt_web_environment": "disabled",
    },
    inputs = [],
    outputs = [
        "//build_defs/internal_do_not_use:experimental_emulate_j2wasm",
        "//:j2kt_web_environment",
    ],
)

_j2wasm_application_with_j2cl_jsinterop = rule(
    implementation = _impl_j2wasm_application_with_j2cl_jsinterop,
    attrs = dict(_J2WASM_APP_ATTRS, deps = attr.label_list(providers = [J2clInfo])),
    cfg = _emulate_j2wasm_transition,
    fragments = ["js"],
    outputs = _J2WASM_APP_OUTPUTS,
)

def j2wasm_application(name, defines = dict(), experimental_emulate_j2cl_jsinterop = False, **kwargs):
    """Defines a J2Wasm application (`name`) and its development version (`name_dev`).

    Args:
      name: Target name.
      defines: Defines passed to the application.
      experimental_emulate_j2cl_jsinterop: If True, allows the application to depend on j2cl_library
        targets (instead of j2wasm_library targets), using the custom_descriptors_jsinterop
        feature set.
      **kwargs: Other application attributes.
    """
    app_rule = _j2wasm_application_with_j2cl_jsinterop if experimental_emulate_j2cl_jsinterop else _j2wasm_application

    default_defines = {
        "J2WASM_DEBUG": "TRUE",
        "jre.strictFpToString": "DISABLED",
        "jre.checkedMode": "ENABLED",
        "jre.checks.checkLevel": "NORMAL",
        "jre.checks.bounds": "AUTO",
        "jre.checks.api": "AUTO",
        "jre.checks.numeric": "AUTO",
        "jre.checks.type": "AUTO",
        "jre.logging.logLevel": "ALL",
        "jre.logging.simpleConsoleHandler": "ENABLED",
        "jre.classMetadata": "SIMPLE",
    }

    dev_defines = dict(default_defines)
    dev_defines.update(defines)

    optimized_defines = dict(default_defines)
    optimized_defines.update({
        "J2WASM_DEBUG": "FALSE",
        "jre.checkedMode": "DISABLED",
        "jre.checks.checkLevel": "MINIMAL",
        "jre.logging.logLevel": "OFF",
        "jre.logging.simpleConsoleHandler": "DISABLED",
        "jre.classMetadata": "STRIPPED",
    })
    optimized_defines.update(defines)

    transpiler_args = kwargs.pop("internal_transpiler_args", [])

    # Global analyses run before each optimization round (-O3/-Os) of the last stage:
    #  - mark functions that never return, so that the round's optimize-noreturn/DCE can
    #    remove the code after calls to them.
    #  - remove parameters that are unused or only forwarded to other unused parameters
    #    (fixed-point dead argument elimination, also covering indirectly called functions).
    round_prelude = [
        "--mark-noreturn",
        "--dae2",
    ]

    app_rule(
        name = name,
        binaryen_args = [
            # Stage 1
            # Optimization flags (affecting passes in general) included at the beginning of stage.
            # Avoid inlining once functions to preserve their shape.
            "--no-inline=*_<once>_*",
            # Specific list of passes: The order and count of these flags does
            # matter. First -O3 will be the slowest, so we isolate it in a
            # stage1 invocation (due to go/forge-limits for time).
            # The pass that merges itables into vtables needs to be run only once as the first pass.
            "--merge-j2cl-itables",
            "-O3",
            "--optimize-j2cl",
            "--gufa",
            "--unsubtyping",
            "-O3",
            "--optimize-j2cl",
            "-O3",
            "--optimize-j2cl",

            # Stage 2
            _STAGE_SEPARATOR,
            # Optimization flags (affecting passes in general) included at the beginning of stage.
            # Avoid inlining once functions to preserve their shape.
            "--no-inline=*_<once>_*",
            "--partial-inlining-ifs=4",
            "-fimfs=25",
            # Specific list of passes:
            # Two cycles of GUFA followed by two rounds of -O3.
            # First cycle:
            "--gufa",
            "--unsubtyping",
            "-O3",
            "--optimize-j2cl",
            "-O3",
            "--optimize-j2cl",

            # Second cycle (global effects are generated for its last -O3 round):
            "--gufa",
            "--unsubtyping",
            "-O3",
            "--optimize-j2cl",
            "--generate-global-effects",
            "-O3",
            "--optimize-j2cl",

            # Stage 3
            _STAGE_SEPARATOR,
            # Optimization flags (affecting passes in general) included at the beginning of stage.
            # Only allow partial inlining since they only executed once.
            "--no-full-inline=*_<once>_*",
            "--partial-inlining-ifs=4",
            # Specific list of passes:
            "--intrinsic-lowering",
        ] + round_prelude + [
            # Type-SSA bracketed GUFA: give allocation sites their own types so that
            # GUFA can be more precise, then merge back the types that did not diverge.
            # Refine the field types only after merging; refining before merging makes
            # the output significantly larger.
            "--type-ssa",
            "--gufa-optimizing",
            "--type-merging",
            "--type-refining-gufa",
            "--unsubtyping",
            # Get several rounds of -O3 after intrinsic lowering.
            "-O3",
            "--optimize-j2cl",
        ] + round_prelude + [
            "-O3",
            "--optimize-j2cl",
            # Specialize functions for their call contexts, e.g. for constant
            # arguments.
            "--monomorphize",
            "--type-merging",
            "--generate-global-effects",
        ] + round_prelude + [
            "-O3",
            # -O3 already runs cfp-reftest before its function passes, but the final -Os
            # round only runs cfp. Run it once more after the last -O3 round.
            "--cfp-reftest",
            "--optimize-j2cl",

            # Final round: lower strings, clean up the types and finish with a size
            # focused round (which includes remove-unused-module-elements and
            # reorder-globals).
            "--string-lowering-magic-imports-assert",
            "--unsubtyping",
            "--type-merging",
        ] + round_prelude + [
            "-Os",
            # -Os also sets the default levels for the standalone passes of the stage;
            # restore them.
            "--optimize-level=3",
            "--shrink-level=0",
            # Remove toolchain-specific annotations (e.g. `@binaryen.js.called`)
            # that are only needed by Binaryen optimization passes so that they
            # are not emitted in a custom section and don't contribute to the
            # module size.
            "--strip-toolchain-annotations",

            # Mark all types as 'final' that we can, to help VMs at runtime.
            "--type-finalizing",
            # Improve size by reordering types. Must be the last type optimization.
            "--reorder-types",
        ],
        transpiler_args = transpiler_args,
        defines = ["%s=%s" % (k, v) for (k, v) in optimized_defines.items()],
        **kwargs
    )
    app_rule(
        name = name + "_dev",
        binaryen_args = [
            "--debuginfo",
            "--intrinsic-lowering",
            "--string-lowering-magic-imports-assert",
            # Remove the intrinsic import declarations which are not removed by lowering itself.
            "--remove-unused-module-elements",
        ],
        transpiler_args = transpiler_args,
        defines = ["%s=%s" % (k, v) for (k, v) in dev_defines.items()],
        **kwargs
    )
