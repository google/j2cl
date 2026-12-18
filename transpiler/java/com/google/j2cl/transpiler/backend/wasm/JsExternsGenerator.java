/*
 * Copyright 2025 Google Inc.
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
package com.google.j2cl.transpiler.backend.wasm;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Predicates.not;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.j2cl.transpiler.ast.AstUtils.isWasmJsExportedType;
import static com.google.j2cl.transpiler.backend.closure.ClosureGenerationEnvironment.isDeprecated;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.j2cl.common.OutputUtils.Output;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.FieldDescriptor.FieldOrigin;
import com.google.j2cl.transpiler.ast.JsMemberType;
import com.google.j2cl.transpiler.ast.JsPropertyAccessorPair;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.MemberDescriptor;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodDescriptor.MethodOrigin;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.backend.closure.ImportGatherer;
import com.google.j2cl.transpiler.backend.closure.NativeJavaScriptFile;
import com.google.j2cl.transpiler.backend.common.SourceBuilder;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * Generates JavaScript externs for allowing JavaScript callers to use exported JsTypes.
 *
 * <p>This is to provide typing information, for types and functions, for the exported JsTypes to
 * JavaScript callers. The actual concrete types are created at runtime by Wasm.
 */
final class JsExternsGenerator {

  private static final String OUTPUT_PATH = "externs";

  /** The Closure modules that define the native types referenced by the extern. */
  private final Set<String> referencedNativeModules = new LinkedHashSet<>();

  private final WasmJsInteropClosureGenerationEnvironment closureEnvironment =
      new WasmJsInteropClosureGenerationEnvironment() {
        @Override
        public String aliasForType(TypeDeclaration typeDeclaration) {
          if (typeDeclaration.isExtern() || typeDeclaration.isNative()) {
            // In extern files, externs and native types can be referenced using their Javascript
            // qualified name.
            if (!typeDeclaration.isExtern()) {
              // Native types are defined in Closure modules that are not necessarily
              // goog.require'd by the sources of the library, record them so that they can be
              // goog.requireType'd from the externs wiring. Otherwise the pruning in the
              // library level type checking might drop them and the types would be unknown.
              referencedNativeModules.add(typeDeclaration.getEnclosingModule().getModuleName());
            }
            return typeDeclaration.getQualifiedJsName();
          }
          // Wasm types, on the other hand, need a different alias to be used in their externs
          // definitions.
          return "$j2wasm$externs." + super.aliasForType(typeDeclaration);
        }
      };

  private final Output output;
  private final Type type;
  @Nullable private final NativeJavaScriptFile nativeJavaScriptFile;
  private final ImmutableList<MethodDescriptor> varargsBridges;

  /**
   * Import aliases keyed by module name. This mapping closely matches what is expected to be
   * available per J2CL Closure.
   */
  private final ImmutableMap<String, String> closureImportAliasByModule;

  private JsExternsGenerator(
      Output output,
      Type type,
      @Nullable NativeJavaScriptFile nativeJavaScriptFile,
      ImmutableList<MethodDescriptor> varargsBridges) {
    this.output = output;
    this.type = type;
    this.nativeJavaScriptFile = nativeJavaScriptFile;
    this.varargsBridges = varargsBridges;

    // Collect imports if we have a .native.js file. In this case we must traverse the graph to
    // find all referenced types. Only native types and the types exported from Wasm are defined in
    // Closure modules.
    this.closureImportAliasByModule =
        nativeJavaScriptFile == null
            ? ImmutableMap.of()
            : ImportGatherer.gatherImportAliases(type).entrySet().stream()
                .filter(
                    e -> e.getKey().isNative() || isWasmJsExportedType(e.getKey().toDescriptor()))
                .collect(
                    toImmutableMap(
                        e -> e.getKey().getModuleName(),
                        Map.Entry::getValue,
                        // Different types might be defined by the same module, e.g. nested native
                        // types or multiple native types for the same JavaScript type.
                        (alias, unused) -> alias));
  }

  /** Generates the JavaScript code to support the imports. */
  public static void generateOutputs(
      Output output,
      WasmGenerationEnvironment environment,
      Library library,
      Map<TypeDeclaration, NativeJavaScriptFile> nativeJavaScriptFileByType) {
    if (!environment.isCustomDescriptorsJsInteropEnabled()) {
      return;
    }

    var exportedTypes =
        library
            .streamTypes()
            .filter(t -> isWasmJsExportedType(t.getTypeDescriptor()))
            .collect(toImmutableList());
    if (!exportedTypes.isEmpty()) {
      // For exported types, generate:
      //
      // 1. Externs: Declares exposed methods and fields of the type and records the native modules
      // that need to be required in the wiring. These are all combined into a single externs file.
      //
      // 2. Wiring code: Exposes the type as a goog.module.
      SourceBuilder externsBuilder = new SourceBuilder();
      externsBuilder.appendln("/** @externs */");

      exportedTypes.forEach(t ->
          generateExterns(
              output,
              externsBuilder,
              t,
              nativeJavaScriptFileByType.get(t.getDeclaration()),
              collectExportedVarargsBridges(t)));

      output.write(Path.of(OUTPUT_PATH, "externs.java.js").toString(), externsBuilder.build());
    }

    // Types that are not exported (anonymous classes, including lambda implementors) do not get
    // externs, but still need a wiring module to register varargs prototype patching when they
    // implement an exported varargs method.
    library
        .streamTypes()
        .filter(t -> !isWasmJsExportedType(t.getTypeDescriptor()))
        .forEach(t -> {
          var varargsBridges = collectExportedVarargsBridges(t);
          if (!varargsBridges.isEmpty()) {
            generateVarargsOnlyWiring(output, t, varargsBridges);
          }
        });
  }

  /**
   * Collects the Wasm JS export bridge methods for this type whose JS ABI is varargs.
   *
   * <p>These bridges represent exported static methods, instance methods, and constructors whose
   * JS-facing prototype or constructor needs varargs argument packing.
   */
  static ImmutableList<MethodDescriptor> collectExportedVarargsBridges(Type type) {
    if (!AstUtils.hasOwnWasmJsPrototype(type.getDeclaration())) {
      return ImmutableList.of();
    }
    return type.getMethods().stream()
        .map(Method::getDescriptor)
        .filter(m -> m.getOrigin().isWasmJsExport())
        .filter(m -> m.getBridgeTarget().getAbiDescriptor().isVarargs())
        .collect(toImmutableList());
  }

  private static void generateExterns(
      Output output,
      SourceBuilder externsBuilder,
      Type type,
      @Nullable NativeJavaScriptFile nativeJavaScriptFile,
      ImmutableList<MethodDescriptor> varargsBridges) {
    var externsGenerator =
        new JsExternsGenerator(output, type, nativeJavaScriptFile, varargsBridges);
    externsGenerator.appendExtern(externsBuilder);
    externsGenerator.generateExternsWiring();
  }

  private static void generateVarargsOnlyWiring(
      Output output, Type type, ImmutableList<MethodDescriptor> varargsBridges) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    String qualifiedJsName = typeDeclaration.getQualifiedJsName();
    SourceBuilder sb = new SourceBuilder();
    sb.appendln("goog.module('%s');".formatted(typeDeclaration.getModuleName()));
    sb.newLine();
    sb.appendln("const $j2wasm$JsInteropRuntime = goog.require('j2wasm.JsInteropRuntime');");
    sb.append(
        """

        $j2wasm$JsInteropRuntime.nativeJsInjections.set(
            '%s',
            /** @param {!Function} ctor */
            (ctor) => {
        """
            .formatted(qualifiedJsName));
    appendVarargsPatching(sb, "ctor", varargsBridges);
    sb.appendln("});");
    output.write(Path.of(OUTPUT_PATH, qualifiedJsName + ".java.js").toString(), sb.build());
  }

  private void appendExtern(SourceBuilder sb) {
    if (type.isJsEnum()) {
      appendJsEnum(sb);
      return;
    }
    appendConstructor(sb);
    appendMembers(sb);
  }

  private void appendJsEnum(SourceBuilder sb) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    String valueTypeName = closureEnvironment.getJsEnumValueTypeName(typeDeclaration);
    // Emit an interface so that the value type for the JsEnum is opaque.
    sb.newLine();
    sb.appendln("/**");
    sb.appendln(" * @interface");
    sb.appendln(" */");
    sb.appendln(String.format("%s = function() {};", valueTypeName));

    sb.newLine();
    sb.appendln("/**");
    appendJsDoc(sb, closureEnvironment.getJsDocForType(type));
    sb.appendln(" */");
    sb.append(String.format("%s = ", closureEnvironment.aliasForType(typeDeclaration)));
    sb.openBrace();
    typeDeclaration.getDeclaredFieldDescriptors().stream()
        .filter(FieldDescriptor::isEnumConstant)
        .forEach(f -> {
          sb.newLine();
          if (isDeprecated(f)) {
            sb.appendln("/** @deprecated */");
          }
          sb.append(String.format("%s: {},", f.getSimpleJsName()));
        });
    sb.closeBrace();
    sb.appendln(";");
  }

  /** Appends the constructor extern for the type. */
  private void appendConstructor(SourceBuilder sb) {
    // Retrieve the synthetic factory method for the constructor, if it exists, since the
    // normalization removes the original constructor.
    Method factoryMethod =
        type.getMethod(m ->
            m.getOrigin() == MethodDescriptor.MethodOrigin.SYNTHETIC_FACTORY_FOR_CONSTRUCTOR
                && m.canBeReferencedExternallyForWasm());

    String jsDoc =
        closureEnvironment.getJsDocForType(
            type.toBuilder()
                // If the constructor was not exported, also declare the type as abstract since
                // it cannot be instantiated.
                .setAbstract(factoryMethod == null || type.isAbstract())
                .build());
    sb.appendln("");
    sb.appendln("/**");
    appendJsDoc(sb, jsDoc);
    if (!type.isInterface()) {
      sb.appendln(" * @constructor");
    }
    sb.appendln(" */");
    sb.append(
        String.format("%s = function", closureEnvironment.aliasForType(type.getDeclaration())));

    closureEnvironment.emitParameters(
        sb, factoryMethod != null ? factoryMethod : getEmptyConstructorStub(type));
    sb.appendln("{};");
  }

  /** Creates an empty constructor stub to be used when the constructor is not exported to JS. */
  private static Method getEmptyConstructorStub(Type type) {
    return Method.builder()
        .setMethodDescriptor(AstUtils.createImplicitConstructorDescriptor(type.getTypeDescriptor()))
        .setSourcePosition(SourcePosition.NONE)
        .build();
  }

  private void appendMembers(SourceBuilder sb) {
    ImmutableList<MemberDescriptor> exportedMembers =
        streamExportedMembers(type).collect(toImmutableList());
    Stream.concat(
            exportedMembers.stream(),
            JsPropertyAccessorPair.streamFrom(exportedMembers.stream())
                .map(JsExternsGenerator::toFieldDescriptor))
        .forEach(member -> {
          switch (member) {
            case FieldDescriptor f -> appendField(sb, f);
            // Skip JsProperty methods since they are handled as fields above and skip
            // JsConstructor methods since they have special handling.
            case MethodDescriptor m when m.isJsMethod() -> appendMethod(sb, m);
            default -> {}
          }
        });
  }

  private void appendField(SourceBuilder sb, FieldDescriptor fieldDescriptor) {
    var propertyJsDoc = closureEnvironment.getJsDocForField(fieldDescriptor);
    var propertyQualifiedName = getMemberProperty(fieldDescriptor);
    sb.append(
        """

        /** %s */
        %s;
        """
            .formatted(propertyJsDoc, propertyQualifiedName));
  }

  private void appendMethod(SourceBuilder sb, MethodDescriptor methodDescriptor) {
    var method = createMethodStub(methodDescriptor);
    sb.newLine();
    sb.appendln("/**");
    String jsDoc = closureEnvironment.getJsDocForMethod(method);
    appendJsDoc(sb, jsDoc);
    sb.appendln(" */");
    sb.append(String.format("%s = function", getMemberProperty(methodDescriptor)));
    closureEnvironment.emitParameters(sb, method);
    sb.appendln("{};");
  }

  /**
   * Streams all exported methods for the given type.
   *
   * <p>This also includes injected members, which must also be declared in the extern.
   */
  private static Stream<MemberDescriptor> streamExportedMembers(Type type) {
    // Stream members from the type declaration since some members are not present in the Type
    // object (e.g. compile time constant fields)
    var exportedMembers =
        Stream.concat(
                type.getDeclaration().getDeclaredMethodDescriptors().stream(),
                type.getDeclaration().getDeclaredFieldDescriptors().stream())
            .filter(not(MemberDescriptor::isSynthetic))
            .filter(MemberDescriptor::canBeReferencedExternallyForWasm);

    // Add injected members.
    return Stream.concat(
        exportedMembers,
        type.getDeclaration().getDeclaredMethodDescriptors().stream()
            .filter(AstUtils::isWasmNativeJsMember));
  }

  /**
   * Returns a field descriptor representing the getter/setter pair which can be used to generate
   * the extern as if it were a field.
   */
  private static FieldDescriptor toFieldDescriptor(JsPropertyAccessorPair pair) {
    MethodDescriptor accessor = pair.getGetterOrSetter();
    return FieldDescriptor.builder()
        .setEnclosingTypeDescriptor(accessor.getEnclosingTypeDescriptor())
        .setName(accessor.getSimpleJsName())
        .setTypeDescriptor(pair.getTypeDescriptor())
        .setStatic(accessor.isStatic())
        // Mark as synthetic so it is not treated as a record component backing field, which has
        // special handling in FieldDescriptor that makes it not externally referenceable (and
        // thus emitted with @nodts).
        .setOrigin(FieldOrigin.SYNTHETIC_FIELD)
        // If there is no setter, mark as final so that @const is emitted for read-only properties.
        .setFinal(
            pair.isReadOnly()
                // We cannot declare injected properties as final since they are defined in
                // the '.native.js' file through assignment.
                && !AstUtils.isWasmNativeJsMember(accessor))
        .setOriginalJsInfo(
            accessor.getJsInfo().toBuilder()
                .setJsName(accessor.getSimpleJsName())
                .setJsMemberType(JsMemberType.PROPERTY)
                .build())
        .build();
  }

  /**
   * Creates a Method stub to reuse the logic in ClosureTypesGenerator to emit JSDoc.
   *
   * <p>Note: This is needed because the method descriptors need to be modified to emit correct
   * externs (e.g. aligning varargs with the JS ABI, removing abstract, etc).
   */
  private static Method createMethodStub(MethodDescriptor methodDescriptor) {
    // Externs are only emitted for declared methods, whose parameters, including whether the last
    // one is varargs, define the JS calling convention used by the export bridges.
    checkState(methodDescriptor.getAbiDescriptor() == methodDescriptor);
    return Method.builder()
        .setMethodDescriptor(
            methodDescriptor.toBuilder()
                // Methods declared in externs should not be declared as abstract since we are only
                // defining the JavaScript contract.
                .setAbstract(false)
                .build())
        .setParameters(
            AstUtils.createParameterVariables(methodDescriptor.getParameterDescriptors()))
        .setSourcePosition(SourcePosition.NONE)
        .build();
  }

  private String getMemberProperty(MemberDescriptor memberDescriptor) {
    return String.format(
        "%s%s.%s",
        closureEnvironment.aliasForType(memberDescriptor.getEnclosingTypeDescriptor()),
        memberDescriptor.isStatic() ? "" : ".prototype",
        memberDescriptor.getSimpleJsName());
  }

  /** Renders a JsDoc clause. The provided jsdoc can be single line or multi-line. */
  private void appendJsDoc(SourceBuilder sb, String jsDoc) {
    if (jsDoc.isEmpty()) {
      return;
    }
    if (jsDoc.endsWith("\n")) {
      sb.append(jsDoc);
    } else {
      // Single line jsdoc - turn it into a multi-line jsdoc by prepending a "*" and appending a
      // newline.
      sb.appendln(" *" + jsDoc);
    }
  }

  private void generateExternsWiring() {
    // Output to externs/my.package.MyClass.java.js
    output.write(
        Path.of(OUTPUT_PATH, type.getDeclaration().getQualifiedJsName() + ".java.js").toString(),
        getExternsWiringContent());
  }

  private String getExternsWiringContent() {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    SourceBuilder sb = new SourceBuilder();

    appendModulePrologue(sb, typeDeclaration);

    // Unique name for the type, used for the local, e.g., 'my_package_MyClass'.
    String localAlias = closureEnvironment.longAliasForType(typeDeclaration);

    boolean hasNativeJs = nativeJavaScriptFile != null;
    // The JavaScript constructor of the type only exists if the type has its own JavaScript
    // prototype.
    boolean hasJsConstructor = AstUtils.hasOwnWasmJsPrototype(typeDeclaration);
    if ((hasNativeJs && hasJsConstructor)
        || type.getMembers().stream().anyMatch(AstUtils::isExposedToJsViaConstructor)) {
      appendConstructorProxy(sb, typeDeclaration, localAlias);
    } else {
      appendTypeAlias(sb, typeDeclaration, localAlias);
    }

    appendExports(sb, localAlias);

    if (hasNativeJs || !varargsBridges.isEmpty()) {
      appendNativeJs(sb, typeDeclaration, localAlias, hasJsConstructor);
    }
    return sb.build();
  }

  /**
   * Finds Closure imports, e.g. {@code const Foo = goog.require('Foo');}.
   *
   * <p>Closure only allows these calls as statements by themselves or as the initializer of a
   * declaration at the top level of the module, so a line containing one is an import statement.
   */
  private static final Pattern GOOG_IMPORT =
      Pattern.compile("\\bgoog\\.(require|requireType|forwardDeclare)\\([^)]+\\);$");

  /** Appends the goog.module declaration of the externs wiring and its imports. */
  private void appendModulePrologue(SourceBuilder sb, TypeDeclaration typeDeclaration) {
    String moduleName = typeDeclaration.getModuleName();

    sb.appendln("goog.module('%s');".formatted(moduleName));
    sb.newLine();
    sb.appendln("const $j2wasm$JsInteropRuntime = goog.require('j2wasm.JsInteropRuntime');");

    // For imports, emit matching lines as is near the top of the module.
    getNativeJsLines().filter(GOOG_IMPORT.asPredicate()).forEach(sb::appendln);

    closureImportAliasByModule.forEach((module, alias) -> {
      if (!module.equals(moduleName)) {
        sb.appendln("const %s = goog.requireType('%s');".formatted(alias, module));
      }
    });

    // Require native modules that are not already required. This is a fallback for types without
    // a '.native.js' file.
    referencedNativeModules.stream()
        .filter(not(moduleName::equals))
        .filter(not(closureImportAliasByModule::containsKey))
        .forEach(module -> sb.appendln("goog.requireType('%s');".formatted(module)));
    sb.newLine();
  }

  private void appendConstructorProxy(
      SourceBuilder sb, TypeDeclaration typeDeclaration, String localAlias) {
    // Name of the extern, e.g., '$j2wasm$externs.my_package_MyClass'.
    String externName = closureEnvironment.aliasForType(typeDeclaration);
    sb.appendln("/** @const {typeof %s} */".formatted(externName));
    sb.appendln(
        "const %s = $j2wasm$JsInteropRuntime.constructorProxy('%s'%s);"
            .formatted(
                localAlias,
                // The constructor key to get the proxy is the qualified JS name of the type, e.g.,
                // 'my.package.MyClass'
                typeDeclaration.getQualifiedJsName(),
                // The proxy collects the varargs of a varargs constructor into an array.
                varargsBridges.stream()
                    .filter(m -> m.getOrigin() == MethodOrigin.WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE)
                    .map(m -> ", " + (m.getParameterDescriptors().size() - 1))
                    .findFirst()
                    .orElse("")));
    sb.newLine();
  }

  private void appendTypeAlias(
      SourceBuilder sb, TypeDeclaration typeDeclaration, String localAlias) {
    // Name of the extern, e.g., '$j2wasm$externs.my_package_MyClass'.
    String externName = closureEnvironment.aliasForType(typeDeclaration);
    sb.appendln("/** @typedef {%s} */".formatted(externName));
    sb.appendln("let %s;".formatted(localAlias));
    sb.newLine();
  }

  private static void appendExports(SourceBuilder sb, String localAlias) {
    sb.appendln("exports = %s;".formatted(localAlias));
  }

  /**
   * Appends the code that registers the code from the '.native.js' file of the type into the
   * nativeJsInjections map.
   */
  private void appendNativeJs(
      SourceBuilder sb,
      TypeDeclaration typeDeclaration,
      String longAliasName,
      boolean hasJsConstructor) {
    // Register the injection function keyed by constructor ID.
    //
    // The code in '.native.js' files is written against the JavaScript constructor of the type
    // (e.g. {@code Foo.prototype.bar = function() {...}}), which is only created by Wasm when the
    // module is instantiated. Hence the native code cannot be emitted at the top level of the
    // module, and is instead wrapped in a function that is registered in this map to be later
    // invoked when able.
    //
    //   $j2wasm$JsInteropRuntime.nativeJsInjections.set(
    //       'my.package.MyClass',
    //       /** @param {typeof $j2wasm$externs.my_package_MyClass} my_package_MyClass */
    //       (my_package_MyClass) => {
    //         ...
    //       });

    // The constructor ID is the qualified JS name of the type, e.g., 'my.package.MyClass'.
    String qualifiedJsName = typeDeclaration.getQualifiedJsName();

    if (!hasJsConstructor) {
      // Types without a JavaScript constructor can only have initialization code in their
      // '.native.js' files, in which case the function receives `undefined`.
      // This happens, for example, for types with no JS members but still having a '.native.js'
      // file.
      sb.append(
          """

          $j2wasm$JsInteropRuntime.nativeJsInjections.set('%s', () => {
          """
              .formatted(qualifiedJsName));

      appendNativeJsContent(sb);

      sb.appendln("});");
      return;
    }

    sb.append(
        """

        $j2wasm$JsInteropRuntime.nativeJsInjections.set(
            '%1$s',
            /** @param {typeof %2$s} %3$s */
            (%3$s) => {
        """
            .formatted(
                qualifiedJsName, closureEnvironment.aliasForType(typeDeclaration), longAliasName));

    // Install the varargs wrappers first so that they are in place when the native code runs.
    if (!varargsBridges.isEmpty()) {
      appendVarargsPatching(sb, longAliasName, varargsBridges);
    }

    if (nativeJavaScriptFile != null) {
      // Make the constructor available to the native code under the simple JS name in the absence
      // of collisions.
      String shortAliasName = closureImportAliasByModule.get(typeDeclaration.getModuleName());
      if (!shortAliasName.equals(longAliasName)) {
        sb.appendln("  const %s = %s;".formatted(shortAliasName, longAliasName));
        sb.newLine();
      }

      appendNativeJsContent(sb);
    }

    sb.appendln("});");
  }

  /**
   * Appends explicit prototype and constructor patching statements to wrap exported varargs members
   * so they pack trailing JS arguments into an array before calling into Wasm.
   *
   * <p>The index passed to the wrappers is that of the varargs parameter, which is the last one, in
   * the export bridge.
   */
  private static void appendVarargsPatching(
      SourceBuilder sb, String ctorAlias, ImmutableList<MethodDescriptor> varargsBridges) {
    varargsBridges.forEach(m ->
        sb.appendln(
            switch (m.getOrigin()) {
              // Static methods are installed on the constructor and instance methods on
              // the prototype, e.g. wrapVarargsMethod(Foo.prototype, 'method', 1);
              case WASM_JS_METHOD_EXPORT_BRIDGE ->
                  "  $j2wasm$JsInteropRuntime.wrapVarargsMethod(%s%s, '%s', %d);"
                      .formatted(
                          ctorAlias,
                          m.isStatic() ? "" : ".prototype",
                          m.getBridgeTarget().getSimpleJsName(),
                          m.getParameterDescriptors().size() - 1);
              // `instance.constructor` is the constructor export bridge, which expects the
              // varargs already collected into a JS array. Point it to the exported constructor
              // proxy, which collects them, so `new instance.constructor(1, 2)` works like
              // `new Foo(1, 2)`.
              case WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE ->
                  "  %s.prototype.constructor = exports;".formatted(ctorAlias);
              default -> throw new IllegalStateException(m.getOrigin().toString());
            }));
  }

  /** Appends the code from the '.native.js' file. */
  private void appendNativeJsContent(SourceBuilder sb) {
    // Emit the native code, skipping imports. We don't do any indentation which preserves
    // multi-line literals.
    getNativeJsLines().filter(GOOG_IMPORT.asPredicate().negate()).forEach(sb::appendln);
  }

  private Stream<String> getNativeJsLines() {
    return nativeJavaScriptFile == null
        ? Stream.empty()
        : nativeJavaScriptFile.getContent().lines();
  }
}
