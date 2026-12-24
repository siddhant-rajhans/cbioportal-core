/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.mskcc.cbio.portal.integrationTest.incremental;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mskcc.cbio.portal.dao.DaoGeneticProfile;
import org.mskcc.cbio.portal.dao.JdbcUtil;
import org.mskcc.cbio.portal.integrationTest.IntegrationTestBase;
import org.mskcc.cbio.portal.scripts.ImportProfileData;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import static org.junit.Assert.assertEquals;

/**
 * Tests the mutation counts by keyword, which the portal shows as the frequency of a mutation in the cohort.
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(locations = { "classpath:/applicationContext-dao.xml" })
public class TestIncrementalMutationCountByKeyword extends IntegrationTestBase {

    /**
     * Test that the counts of a second upload replace the counts of the first one.
     */
    @Test
    public void testCountsAfterSecondUpload() throws SQLException {
        // AKT1, AKT2 and AKT3 mutations of TCGA-A1-A0SE-01
        importMutations("insert_mutation_data");
        assertEquals(List.of(
            "207, AKT1 D820 missense, 1 of 1",
            "208, AKT2 V277 missense, 1 of 1",
            "672, BRCA1 C61 missense, 1 of 2",
            "672, BRCA1 truncating, 2 of 2",
            "10000, AKT3 F628 missense, 1 of 1"
        ), getCounts());

        // the same AKT1 and AKT2 mutations in TCGA-A1-A0SH-01, and BRCA1 F628L instead of its Q934* and C61G
        importMutations("update_mutation_data");
        assertEquals(List.of(
            "207, AKT1 D820 missense, 2 of 2",
            "208, AKT2 V277 missense, 2 of 2",
            "672, BRCA1 F628 missense, 1 of 2",
            "672, BRCA1 truncating, 1 of 2",
            "10000, AKT3 F628 missense, 1 of 1"
        ), getCounts());
    }

    /**
     * Test that uploading the same file again keeps the counts, although ClickHouse skips repeated inserts.
     */
    @Test
    public void testCountsAfterUploadOfSameFile() throws SQLException {
        skipRepeatedInserts("mutation_count_by_keyword");
        importMutations("insert_mutation_data");
        List<String> counts = getCounts();
        assertEquals(5, counts.size());

        importMutations("insert_mutation_data");
        assertEquals(counts, getCounts());
    }

    /**
     * Test that a mutation without a keyword, here BRAF N486_P490del, has a row with keyword NULL.
     * The portal looks for this row to show in how many samples the gene is mutated.
     */
    @Test
    public void testCountsOfMutationWithoutKeyword() throws SQLException {
        importMutations("mutation_data_without_keyword");

        assertEquals(List.of(
            "672, BRCA1 C61 missense, 1 of 2",
            "672, BRCA1 truncating, 2 of 2",
            "673, BRAF V600 missense, 1 of 2",
            "673, (NULL), 0 of 2"
        ), getCounts());
    }

    private static void importMutations(String folder) {
        File dataFolder = new File("src/test/resources/incremental/", folder);
        new ImportProfileData(new String[] {
            "--loadMode", "bulkLoad",
            "--meta", new File(dataFolder, "meta_mutations.txt").getAbsolutePath(),
            "--data", new File(dataFolder, "data_mutations_extended.txt").getAbsolutePath(),
            "--overwrite-existing",
        }).run();
    }

    /**
     * Get "gene, keyword, samples with the keyword of samples with a mutation of the gene" of each row of the profile.
     */
    private static List<String> getCounts() throws SQLException {
        int geneticProfileId = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations").getGeneticProfileId();
        try (Connection con = JdbcUtil.getDataSource().getConnection();
             PreparedStatement pstmt = con.prepareStatement(
                 "SELECT entrez_gene_id, ifNull(keyword, '(NULL)'), keyword_count, gene_count FROM mutation_count_by_keyword " +
                 "WHERE genetic_profile_id = ? ORDER BY entrez_gene_id, keyword NULLS LAST, keyword_count, gene_count")) {
            pstmt.setInt(1, geneticProfileId);
            List<String> counts = new ArrayList<>();
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    counts.add(rs.getLong(1) + ", " + rs.getString(2) + ", " + rs.getInt(3) + " of " + rs.getInt(4));
                }
            }
            return counts;
        }
    }

}
