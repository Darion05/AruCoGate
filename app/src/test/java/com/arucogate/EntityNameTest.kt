package com.arucogate

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class EntityNameTest {

    @Test
    fun acceptsValidNames() {
        listOf("circuit_20261103_1405", "a", "a1", "half_adder", "p8a_test_circuit", "x_1_y")
            .forEach { assertNull(it, EntityName.validate(it)) }
    }

    @Test
    fun defaultNameIsValid() {
        assertNull(EntityName.validate(EntityName.default(Date())))
    }

    @Test
    fun rejectsBadSyntax() {
        listOf("", "1abc", "_abc", "abc_", "a__b", "a-b", "a b", "név")
            .forEach { assertNotNull(it, EntityName.validate(it)) }
    }

    // D-08 / CR-01.50 (provisional): entity names are lower case only.
    @Test
    fun rejectsUpperCase() {
        listOf("A1", "Circuit_A", "halfAdder", "CIRCUIT")
            .forEach { assertNotNull(it, EntityName.validate(it)) }
    }

    @Test
    fun rejectsReservedWordsCaseInsensitive() {
        listOf("signal", "AND", "Entity", "xnor", "process", "in", "out")
            .forEach { assertNotNull(it, EntityName.validate(it)) }
    }
}
