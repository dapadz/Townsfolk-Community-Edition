package com.eli.townsfolk.village.health;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class ClinicTest {
    @Test
    void costSharingUsesWholePenniesAndPreservesMedicalExemptions() {
        var policy = new Clinic();
        assertEquals(Clinic.MIXED, policy.get(Clinic.MODE));
        assertEquals(50, policy.subsidy(101, false, false, false, false));
        assertEquals(101, policy.subsidy(101, true, false, false, false));
        assertEquals(101, policy.subsidy(101, false, true, false, false));
        assertTrue(policy.configure(Clinic.MODE, Clinic.PAID));
        assertEquals(0, policy.subsidy(101, false, false, false, false));
        assertEquals(101, policy.subsidy(101, false, false, false, true));
        assertTrue(policy.configure(Clinic.POOR, 1));
        assertEquals(101, policy.subsidy(101, false, false, true, false));
        assertTrue(policy.configure(Clinic.MODE, Clinic.FREE));
        assertEquals(101, policy.subsidy(101, false, false, false, false));
    }

    @Test
    void oldClinicsUseDefaultsAndOnlyValidUpdatesSurviveReload() {
        var policy = new Clinic();
        policy.load(new CompoundTag());
        assertEquals(25, policy.get(Clinic.EXAM));
        assertEquals(10, policy.get(Clinic.FOLLOW));
        assertEquals(50, policy.get(Clinic.VISIT));
        assertEquals(50, policy.get(Clinic.ORDINARY));
        assertEquals(100, policy.get(Clinic.TRAUMA));
        assertEquals(100, policy.get(Clinic.DAY));
        assertEquals(200, policy.get(Clinic.COMPLEX));
        assertFalse(policy.configure(Long.MAX_VALUE, 0));
        assertFalse(policy.configure(Clinic.MODE, -1));
        assertFalse(policy.configure(Clinic.CHILD, 2));
        assertFalse(policy.configure(Clinic.SHARE, 101));
        assertFalse(policy.configure(Clinic.DAY, Long.MAX_VALUE));
        assertTrue(policy.configure(Clinic.SHARE, 75));
        assertTrue(policy.configure(Clinic.COMPLEX, 300));
        var stored = policy.save();
        policy.configure(Clinic.SHARE, 0);
        var restored = new Clinic();
        restored.load(stored);
        assertEquals(75, restored.subsidy(100, false, false, false, false));
        assertEquals(300, restored.get(Clinic.COMPLEX));
    }

    @Test
    void medicalRecordPreservesAssignedTreatmentButNeverUnfinishedAppointments() {
        var chart = new PatientRecord();
        chart.diagnosis = Diagnosis.FRACTURE;
        chart.dressingUntil = 900;
        chart.followUp = 1800;
        chart.examined = 500;
        chart.claimUntil = 1200;
        chart.attendant = java.util.UUID.randomUUID();
        var restored = new PatientRecord();
        restored.load(chart.save());
        assertEquals(Diagnosis.FRACTURE, restored.diagnosis);
        assertEquals(900, restored.dressingUntil);
        assertFalse(restored.needsExam(1799));
        assertTrue(restored.needsExam(1800));
        assertFalse(restored.requesting(550));
        assertEquals(Diagnosis.NONE, Diagnosis.byName("unknown"));
    }
}
