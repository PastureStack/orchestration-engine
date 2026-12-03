package io.cattle.platform.resources;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.commons.io.serialization.ValidatingObjectInputStream;

/** Test-only reader for the exact class graph present in the frozen schema fixtures. */
final class FrozenSchemaInput {
    private static final String[] TYPES = {
        "io.github.ibuildthecloud.gdapi.model.Action", "io.github.ibuildthecloud.gdapi.model.FieldType",
        "io.github.ibuildthecloud.gdapi.model.Filter", "io.github.ibuildthecloud.gdapi.model.impl.FieldImpl",
        "io.github.ibuildthecloud.gdapi.model.impl.SchemaImpl", "java.lang.Boolean", "java.lang.Enum",
        "java.lang.Integer", "java.lang.Long", "java.lang.Number", "java.lang.String", "[Ljava.lang.String;",
        "java.util.ArrayList", "java.util.Arrays$ArrayList", "java.util.Collections$EmptyList",
        "java.util.HashMap", "java.util.LinkedHashMap", "java.util.TreeMap"
    };
    private FrozenSchemaInput() { }
    static ValidatingObjectInputStream open(Path path) throws IOException {
        if (Files.size(path) > 16 * 1024 * 1024) throw new IOException("Frozen schema exceeds the input bound");
        return open(Files.newInputStream(path));
    }
    static ValidatingObjectInputStream open(InputStream source) throws IOException {
        var input = ValidatingObjectInputStream.builder().setInputStream(source).get().accept(TYPES);
        input.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                "maxdepth=80;maxrefs=1000000;maxbytes=16777216;maxarray=1000000"));
        return input;
    }
}
