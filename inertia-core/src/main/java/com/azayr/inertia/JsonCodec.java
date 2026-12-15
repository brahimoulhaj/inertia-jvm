package com.azayr.inertia;

import java.util.Map;

/** JSON library abstraction. {@code com.azayr.inertia.jackson.JacksonCodec} covers Jackson 3. */
public interface JsonCodec {

    String write(Object value);

    /** Parses JSON into maps, lists, strings, numbers, booleans and {@code null}. */
    Object read(String json);

    /**
     * Converts an object to its JSON properties. {@link Prop} values must be kept as they are, so
     * that a record may declare {@code Prop} components.
     */
    Map<String, Object> toMap(Object value);

    /** Converts a value to what {@link #read} would return for its JSON. */
    Object toTree(Object value);
}
