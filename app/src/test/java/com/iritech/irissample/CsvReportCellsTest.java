package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class CsvReportCellsTest {
    @Test public void reportTextKeepsEmptyColumnsVietnameseAndQuotes() {
        assertEquals(";;Tên tiếng Việt;\"A;B\";\"Nói \"\"Có\"\"\";\"a\r\nb\"",
                CsvReportCells.join(";", null, "", "Tên tiếng Việt", "A;B", "Nói \"Có\"", "a\r\nb"));
        assertEquals("", CsvReportCells.join(";"));
        assertEquals("-;08:00;0;100%", CsvReportCells.join(";", "-", "08:00", "0", "100%"));
    }

    @Test public void spreadsheetExpressionsAndLeadingControlsAreText() {
        for (String value : new String[]{"=1+1", "+1", "-1", "@SUM(A1)", "  =1", "\uFEFF=1", "\t=1", "\n=1", "\r=1"}) {
            String encoded = CsvReportCells.cell(value, ";");
            assertTrue(value, encoded.startsWith("'") || encoded.startsWith("\"'"));
        }
        assertEquals("\"'+SUM(1;2)\"", CsvReportCells.cell("+SUM(1;2)", ";"));
        assertEquals("O'Connor", CsvReportCells.cell("O'Connor", ";"));
    }
}
