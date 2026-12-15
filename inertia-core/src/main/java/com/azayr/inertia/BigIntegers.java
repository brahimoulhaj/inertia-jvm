package com.azayr.inertia;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Marks integers that JavaScript numbers cannot represent exactly. */
final class BigIntegers {

    private static final BigInteger MAX_SAFE = BigInteger.valueOf((1L << 53) - 1);

    private BigIntegers() {
    }

    static Object mark(Object tree) {
        if (tree instanceof Map<?, ?> map) {
            Map<Object, Object> result = new LinkedHashMap<>();
            map.forEach((key, value) -> result.put(key, mark(value)));
            return result;
        }
        if (tree instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            list.forEach(value -> result.add(mark(value)));
            return result;
        }
        if (tree instanceof Long || tree instanceof BigInteger) {
            BigInteger number = new BigInteger(tree.toString());
            return number.abs().compareTo(MAX_SAFE) > 0 ? Map.of("$bigint", number.toString()) : tree;
        }
        return tree;
    }
}
