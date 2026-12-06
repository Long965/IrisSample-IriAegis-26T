package com.iritech.irissample;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import static org.junit.Assert.*;

/** Configuration regression only: actual Android transport behavior needs device verification. */
public class AutomaticBackupPolicyTest {
    private Element read(String name) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/xml/" + name + ".xml")).getDocumentElement();
    }

    private void assertPrivateDataExcluded(Element policy) {
        // Tokens/session preferences, databases, internal files and app-specific external avatars
        // must not bypass the authorized encrypted manual backup/restore workflow.
        for (String domain : new String[]{"root", "file", "database", "sharedpref", "external",
                "device_root", "device_file", "device_database", "device_sharedpref"}) {
            boolean excluded = false;
            NodeList rules = policy.getElementsByTagName("exclude");
            for (int i = 0; i < rules.getLength(); i++) {
                Element rule = (Element) rules.item(i);
                excluded |= domain.equals(rule.getAttribute("domain"))
                        && ".".equals(rule.getAttribute("path"));
            }
            assertTrue("Private data can leave through backup domain: " + domain, excluded);
        }
    }

    @Test public void legacyBackupExcludesPrivateData() throws Exception {
        assertPrivateDataExcluded(read("credential_backup_rules"));
    }

    @Test public void cloudBackupExcludesPrivateData() throws Exception {
        assertPrivateDataExcluded((Element) read("credential_extraction_rules")
                .getElementsByTagName("cloud-backup").item(0));
    }

    @Test public void deviceTransferExcludesPrivateData() throws Exception {
        assertPrivateDataExcluded((Element) read("credential_extraction_rules")
                .getElementsByTagName("device-transfer").item(0));
    }
}
