package org.positronicbrain.robbie.core

import org.junit.Assert.assertEquals
import org.junit.Test

class EntityKindNameTest {
    @Test
    fun anOrganizationEntityIsNotCalledAnOrganization() {
        assertEquals("Company or group", entityKindName("organization"))
    }
}
