package com.example

import com.example.data.provider.NasaDataDto
import com.example.data.provider.NasaRightsEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NasaRightsValidationTest {

    @Test
    fun cleanNasaPublicDomainItem_isAcceptedAsPdm() {
        val dto = NasaDataDto(
            nasaId = "GSFC_2026_001",
            title = "Carina Nebula Deep Field",
            description = "Infrared capture of star formation region by NASA Goddard Space Flight Center. Image Credit: NASA/JPL-Caltech.",
            center = "GSFC",
            keywords = listOf("nebula", "stars", "space"),
        )
        val license = NasaRightsEvaluator.evaluate(dto, "NASA/GSFC")
        assertNotNull(license)
        assertEquals("pdm", license!!.licenseId)
        assertTrue(license.isDownloadAllowed)
        assertTrue(license.isAttributionRequired)
    }

    @Test
    fun thirdPartyCopyrightWireNcNdAndApodItems_areRejected() {
        val samples = listOf(
            NasaDataDto(nasaId = "1", title = "Launch", description = "Photo © 2026 John Smith. All rights reserved."),
            NasaDataDto(nasaId = "2", title = "Eclipse", description = "Editorial use only via Getty Images."),
            NasaDataDto(nasaId = "3", title = "Aurora", description = "Licensed under CC BY-NC 4.0."),
            NasaDataDto(nasaId = "4", title = "Moon", description = "No derivatives (BY-ND) allowed."),
            NasaDataDto(nasaId = "5", title = "APOD Feature", description = "Astronomy Picture of the Day courtesy of external observer."),
            NasaDataDto(nasaId = "6", title = "Official NASA Logo", description = "High resolution NASA meatball vector."),
            NasaDataDto(nasaId = "7", title = "Artemis Mission Patch", description = "Official mission emblem and insignia."),
            NasaDataDto(nasaId = "8", title = "Survey", description = "NASA asset with rights undetermined pending review."),
        )
        samples.forEach { dto ->
            assertNull("Expected exclusion for '${dto.title}'", NasaRightsEvaluator.evaluate(dto, "NASA"))
        }
    }

    @Test
    fun partnerAgencyAndExternalCreditItems_areConservativelyExcluded() {
        val samples = listOf(
            NasaDataDto(nasaId = "PIA999", title = "Pillars of Creation", description = "Captured jointly with ESA/Hubble and STScI."),
            NasaDataDto(nasaId = "JAXA01", title = "Lunar Orbit", description = "Provided by JAXA mission team."),
            NasaDataDto(nasaId = "SPX01", title = "Crew Dragon", description = "SpaceX launch pad photograph."),
            NasaDataDto(nasaId = "EXT01", title = "Galaxy", description = "Image Credit: Jane Doe Observatory."),
            NasaDataDto(nasaId = "UNK01", title = "Horizon", description = "Space photograph without agency center metadata."),
        )
        samples.forEach { dto ->
            assertNull(
                "Expected conservative exclusion for partner/external item '${dto.title}'",
                NasaRightsEvaluator.evaluate(dto, if (dto.nasaId == "UNK01") "Unknown" else "NASA"),
            )
        }
    }
}
