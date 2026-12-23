/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.mskcc.cbio.portal.integrationTest.incremental;

import java.io.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.junit.Test;
import org.mskcc.cbio.portal.dao.ClickHouseConstraintChecker;
import org.mskcc.cbio.portal.dao.DaoCancerStudy;
import org.mskcc.cbio.portal.dao.DaoException;
import org.mskcc.cbio.portal.dao.DaoGenePanel;
import org.mskcc.cbio.portal.dao.DaoGeneticProfile;
import org.mskcc.cbio.portal.dao.DaoSample;
import org.mskcc.cbio.portal.dao.DaoSampleProfile;
import org.mskcc.cbio.portal.dao.JdbcUtil;
import org.mskcc.cbio.portal.model.CancerStudy;
import org.mskcc.cbio.portal.model.ExtendedMutation;
import org.mskcc.cbio.portal.model.GenePanel;
import org.mskcc.cbio.portal.model.GeneticProfile;
import org.mskcc.cbio.portal.model.Sample;
import org.mskcc.cbio.portal.scripts.ImportProfileData;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.mskcc.cbio.portal.integrationTest.IntegrationTestBase;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mskcc.cbio.portal.dao.DaoMutation.getMutations;

/**
 * Tests Incremental Import of Mutation Molecular Data.
 *
 * @author Ruslan Forostianov
 * @author Pieter Lukasse
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(locations = { "classpath:/applicationContext-dao.xml" })
public class TestIncrementalMutationsImport extends IntegrationTestBase {

    public static final String STUDY_ID = "study_tcga_pub";
    private CancerStudy cancerStudy;

    @Before
    public void setUp() throws DaoException {
        cancerStudy = DaoCancerStudy.getCancerStudyByStableId(STUDY_ID);
    }
    /**
     * Test inserting new mutation profile data for existing sample and genetic profile
     */
	@Test
    public void testInsertNewMutationProfileDataForExistingSampleAndProfile() throws DaoException {
        GeneticProfile mutationGeneticProfile = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations");
        assertNotNull(mutationGeneticProfile);
        String mutationDataSampleId = "TCGA-A1-A0SE-01";
        /**
         * this sample does not have mutation data attached
         */
        Sample mutationDataSample = DaoSample.getSampleByCancerStudyAndSampleId(cancerStudy.getInternalId(), mutationDataSampleId);

        File singleTcgaSampleFolder = new File("src/test/resources/incremental/insert_mutation_data/");
        File metaFile = new File(singleTcgaSampleFolder, "meta_mutations.txt");
        File dataFile = new File(singleTcgaSampleFolder, "data_mutations_extended.txt");

        ImportProfileData importProfileData = new ImportProfileData(new String[] {
                "--loadMode", "bulkLoad",
                "--meta", metaFile.getAbsolutePath(),
                "--data", dataFile.getAbsolutePath(),
                "--overwrite-existing",
        });
        importProfileData.run();

        ArrayList<ExtendedMutation> insertedMutations = getMutations(
                mutationGeneticProfile.getGeneticProfileId(),
                mutationDataSample.getInternalId());
        assertEquals(3, insertedMutations.size());
        assertNotNull(insertedMutations.get(0).getEvent());
        assertNotNull(insertedMutations.get(1).getEvent());
        assertNotNull(insertedMutations.get(2).getEvent());
        GenePanel genePanel = DaoGenePanel.getGenePanelByStableId("TSTGNPNLMUTEXT");
        assertEquals("Sample profile has to point to TSTGNPNLMUTEXT panel",
                genePanel.getInternalId(),
                DaoSampleProfile.getPanelId(mutationDataSample.getInternalId(), mutationGeneticProfile.getGeneticProfileId()));
    }
    /**
     * Test updating mutation profile data for existing sample. The mutation genetic profile exists.
     */
    @Test
    public void testUpdateMutationProfileDataForExistingSampleAndProfile() throws DaoException {
        GeneticProfile mutationGeneticProfile = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations");
        assertNotNull(mutationGeneticProfile);
        String mutationDataSampleId = "TCGA-A1-A0SH-01";
        /**
         * this sample does have 2 mutation data rows attached. See seed_mini.sql
         */
        Sample mutationDataSample = DaoSample.getSampleByCancerStudyAndSampleId(cancerStudy.getInternalId(), mutationDataSampleId);

        File singleTcgaSampleFolder = new File("src/test/resources/incremental/update_mutation_data/");
        File metaFile = new File(singleTcgaSampleFolder, "meta_mutations.txt");
        File dataFile = new File(singleTcgaSampleFolder, "data_mutations_extended.txt");

        ImportProfileData importProfileData = new ImportProfileData(new String[] {
                "--loadMode", "bulkLoad",
                "--meta", metaFile.getAbsolutePath(),
                "--data", dataFile.getAbsolutePath(),
                "--overwrite-existing",
        });
        importProfileData.run();

        ArrayList<ExtendedMutation> insertedMutations = getMutations(
                mutationGeneticProfile.getGeneticProfileId(),
                mutationDataSample.getInternalId());
        assertEquals(3, insertedMutations.size());
        assertNotNull(insertedMutations.get(0).getEvent());
        assertNotNull(insertedMutations.get(1).getEvent());
        assertNotNull(insertedMutations.get(2).getEvent());
        Set<Long> entrezIds = insertedMutations.stream().map(m -> m.getEntrezGeneId()).collect(Collectors.toSet());
        Set<Long> expected = Set.of(207L, 208L, 672L);
        assertEquals(expected, entrezIds);
        GenePanel genePanel = DaoGenePanel.getGenePanelByStableId("TSTGNPNLMUTEXT");
        assertEquals("Sample profile has to point to TSTGNPNLMUTEXT panel",
                genePanel.getInternalId(),
                DaoSampleProfile.getPanelId(mutationDataSample.getInternalId(), mutationGeneticProfile.getGeneticProfileId()));
    }

    /**
     * Test that uploading the same file again keeps its mutations, although ClickHouse skips repeated inserts.
     */
    @Test
    public void testUploadSameMutationProfileDataTwice() throws DaoException, SQLException {
        skipRepeatedInserts("mutation");
        GeneticProfile mutationGeneticProfile = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations");
        Sample mutationDataSample = DaoSample.getSampleByCancerStudyAndSampleId(cancerStudy.getInternalId(), "TCGA-A1-A0SE-01");
        File dataFolder = new File("src/test/resources/incremental/insert_mutation_data/");

        for (int upload = 1; upload <= 2; upload++) {
            new ImportProfileData(new String[] {
                    "--loadMode", "bulkLoad",
                    "--meta", new File(dataFolder, "meta_mutations.txt").getAbsolutePath(),
                    "--data", new File(dataFolder, "data_mutations_extended.txt").getAbsolutePath(),
                    "--overwrite-existing",
            }).run();

            assertEquals("Mutations of the sample after upload " + upload, 3,
                    getMutations(mutationGeneticProfile.getGeneticProfileId(), mutationDataSample.getInternalId()).size());
        }
    }

    /**
     * Test that a mutation gets the allele specific copy number of its row in the file,
     * also when its event is new or the file repeats the mutation.
     */
    @Test
    public void testAlleleSpecificCopyNumbersOfNewMutations() throws DaoException, SQLException {
        importMutationsWithAlleleSpecificCopyNumbers();

        // C61G is an event of seed_mini.sql, E17K is new and has three rows in the file, of which the validated one is kept
        assertEquals(List.of("C61G 4", "E17K 3"), getTotalCopyNumbers());
    }

    /**
     * Test that uploading the sample again replaces its allele specific copy numbers, although ClickHouse skips
     * repeated inserts.
     */
    @Test
    public void testAlleleSpecificCopyNumbersAfterSecondUpload() throws DaoException, SQLException {
        skipRepeatedInserts("allele_specific_copy_number");
        importMutationsWithAlleleSpecificCopyNumbers();
        importMutationsWithAlleleSpecificCopyNumbers();

        assertEquals(List.of("C61G 4", "E17K 3"), getTotalCopyNumbers());
    }

    /**
     * Test that uploading the sample also removes its allele specific copy numbers that were stored with event id 0.
     */
    @Test
    public void testUploadRemovesAlleleSpecificCopyNumbersWithEventIdZero() throws DaoException, SQLException {
        GeneticProfile mutationGeneticProfile = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations");
        Sample mutationDataSample = DaoSample.getSampleByCancerStudyAndSampleId(cancerStudy.getInternalId(), "TCGA-A1-A0SH-01");
        try (Connection con = JdbcUtil.getDataSource().getConnection();
             PreparedStatement pstmt = con.prepareStatement(
                 "INSERT INTO allele_specific_copy_number (mutation_event_id, genetic_profile_id, sample_id, total_copy_number) VALUES (0, ?, ?, 2)")) {
            pstmt.setInt(1, mutationGeneticProfile.getGeneticProfileId());
            pstmt.setInt(2, mutationDataSample.getInternalId());
            pstmt.executeUpdate();
        }

        importMutationsWithAlleleSpecificCopyNumbers();

        // no record is left that refers to a missing event
        assertEquals(List.of(), ClickHouseConstraintChecker.findForeignKeyViolations().stream()
                .filter(violation -> violation.refererTable().equals("allele_specific_copy_number"))
                .collect(Collectors.toList()));
    }

    private static void importMutationsWithAlleleSpecificCopyNumbers() throws DaoException {
        File singleTcgaSampleFolder = new File("src/test/resources/incremental/update_mutation_data_ascn/");
        File metaFile = new File(singleTcgaSampleFolder, "meta_mutations.txt");
        File dataFile = new File(singleTcgaSampleFolder, "data_mutations_extended.txt");

        ImportProfileData importProfileData = new ImportProfileData(new String[] {
                "--loadMode", "bulkLoad",
                "--meta", metaFile.getAbsolutePath(),
                "--data", dataFile.getAbsolutePath(),
                "--overwrite-existing",
        });
        importProfileData.run();
    }

    /**
     * Get "protein change, total copy number" of each mutation of the sample, joined like the portal does.
     */
    private List<String> getTotalCopyNumbers() throws DaoException, SQLException {
        GeneticProfile mutationGeneticProfile = DaoGeneticProfile.getGeneticProfileByStableId("study_tcga_pub_mutations");
        Sample mutationDataSample = DaoSample.getSampleByCancerStudyAndSampleId(cancerStudy.getInternalId(), "TCGA-A1-A0SH-01");

        try (Connection con = JdbcUtil.getDataSource().getConnection();
             PreparedStatement pstmt = con.prepareStatement(
                 "SELECT mutation_event.protein_change, allele_specific_copy_number.total_copy_number FROM mutation " +
                 "INNER JOIN mutation_event ON mutation.mutation_event_id = mutation_event.mutation_event_id " +
                 "LEFT JOIN allele_specific_copy_number ON mutation.mutation_event_id = allele_specific_copy_number.mutation_event_id " +
                 "AND mutation.genetic_profile_id = allele_specific_copy_number.genetic_profile_id " +
                 "AND mutation.sample_id = allele_specific_copy_number.sample_id " +
                 "WHERE mutation.genetic_profile_id = ? AND mutation.sample_id = ?")) {
            pstmt.setInt(1, mutationGeneticProfile.getGeneticProfileId());
            pstmt.setInt(2, mutationDataSample.getInternalId());
            List<String> totalCopyNumbers = new ArrayList<>();
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    totalCopyNumbers.add(rs.getString(1) + " " + rs.getString(2));
                }
            }
            Collections.sort(totalCopyNumbers);
            return totalCopyNumbers;
        }
    }

}
