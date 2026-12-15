package com.azayr.inertia.jackson;

import com.azayr.inertia.JsonCodec;
import com.azayr.inertia.Prop;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.util.TokenBuffer;

import java.util.Map;

/** {@link JsonCodec} for Jackson 3. */
public final class JacksonCodec implements JsonCodec {

    private final JsonMapper mapper;

    /** @param mapper the application's mapper, so props serialize like the rest of its JSON */
    public JacksonCodec(JsonMapper mapper) {
        SimpleModule module = new SimpleModule("inertia");
        module.addSerializer(Prop.class, new PropSerializer());
        this.mapper = mapper.rebuild().addModule(module).build();
    }

    @Override
    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }

    @Override
    public Object read(String json) {
        return mapper.readValue(json, Object.class);
    }

    @Override
    public Map<String, Object> toMap(Object value) {
        return mapper.convertValue(value, new TypeReference<>() {
        });
    }

    @Override
    public Object toTree(Object value) {
        return mapper.convertValue(value, Object.class);
    }

    /** Carries props through {@link #toMap} untouched, and rejects them anywhere else. */
    @SuppressWarnings("rawtypes")
    private static final class PropSerializer extends ValueSerializer<Prop> {

        @Override
        public void serialize(Prop prop, JsonGenerator generator, SerializationContext context) {
            // Depth 1 is a property of the props object itself
            if (generator instanceof TokenBuffer && generator.streamWriteContext().getNestingDepth() == 1) {
                generator.writeEmbeddedObject(prop);
                return;
            }
            context.reportMappingProblem("Inertia props only work as a direct property of the page props or "
                    + "inside nested maps, not inside lists or objects (at %s)",
                    generator.streamWriteContext().pathAsPointer());
        }
    }
}
