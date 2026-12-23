package com.example.campuslostfound;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

/** 案例須與 server/test_api.py 的 test_contact_rule 相同。 */
public class ContactRuleTest {
    @Test public void matchesServerRule() {
        for (String ok : new String[]{"a@b.tw", "1234567", "03-9357400", "(03) 935-7400", "+886 912 345 678"})
            assertEquals(ok, true, ContactRule.valid(ok));
        for (String bad : new String[]{"", "abc", "a@b", "a b@c.tw", "123456", "12-34-56", "-------", "0912345678a", "1234567890123456789012345"})
            assertEquals(bad, false, ContactRule.valid(bad));
    }
}
