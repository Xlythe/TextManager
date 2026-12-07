package com.xlythe.sms.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ArrayUtilsTest {
    @Test
    public void concatKeepsOrderAndComponentType() {
        String[] joined = ArrayUtils.concat(new String[] {"a", "b"}, new String[] {"c"});
        assertArrayEquals(new String[] {"a", "b", "c"}, joined);
        assertEquals(String.class, joined.getClass().getComponentType());
    }

    @Test
    public void concatHandlesEmptyArrays() {
        assertArrayEquals(new String[] {"a"}, ArrayUtils.concat(new String[0], new String[] {"a"}));
        assertArrayEquals(new String[0], ArrayUtils.concat(new String[0], new String[0]));
    }
}
