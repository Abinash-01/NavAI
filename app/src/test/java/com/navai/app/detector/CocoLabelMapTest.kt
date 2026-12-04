package com.navai.app.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CocoLabelMapTest {

    @Test
    fun testPersonMapping() {
        val label = CocoLabelMap.getLabel(0)
        assertEquals("person", label)
        val category = CocoLabelMap.categorize(0)
        assertTrue("Category should be Person", category is DetectionCategory.Person)
        val fromString = CocoLabelMap.categorize("person")
        assertTrue("Category should be Person", fromString is DetectionCategory.Person)
    }

    @Test
    fun testVehicleMapping() {
        // Bicycle
        assertEquals("bicycle", CocoLabelMap.getLabel(1))
        val bicycleCat = CocoLabelMap.categorize(1)
        assertTrue(bicycleCat is DetectionCategory.Vehicle && bicycleCat.type == VehicleType.BICYCLE)

        // Car
        assertEquals("car", CocoLabelMap.getLabel(2))
        val carCat = CocoLabelMap.categorize(2)
        assertTrue(carCat is DetectionCategory.Vehicle && carCat.type == VehicleType.CAR)

        // Motorcycle
        assertEquals("motorcycle", CocoLabelMap.getLabel(3))
        val motoCat = CocoLabelMap.categorize(3)
        assertTrue(motoCat is DetectionCategory.Vehicle && motoCat.type == VehicleType.MOTORCYCLE)

        // Bus
        assertEquals("bus", CocoLabelMap.getLabel(5))
        val busCat = CocoLabelMap.categorize(5)
        assertTrue(busCat is DetectionCategory.Vehicle && busCat.type == VehicleType.BUS)

        // Truck
        assertEquals("truck", CocoLabelMap.getLabel(7))
        val truckCat = CocoLabelMap.categorize(7)
        assertTrue(truckCat is DetectionCategory.Vehicle && truckCat.type == VehicleType.TRUCK)
    }

    @Test
    fun testNinetyClassCocoIndicesMatchEfficientDetLite0() {
        // Placeholder index 11 in 90-class COCO must NOT map to stop sign
        assertEquals("object", CocoLabelMap.getLabel(11))
        assertTrue(CocoLabelMap.categorize(11) is DetectionCategory.Other)

        // Actual 90-class obstacle indices
        assertEquals("stop sign", CocoLabelMap.getLabel(12))
        assertTrue(CocoLabelMap.categorize(12) is DetectionCategory.HazardousObstacle)
        assertEquals("parking meter", CocoLabelMap.getLabel(13))
        assertTrue(CocoLabelMap.categorize(13) is DetectionCategory.HazardousObstacle)
        assertEquals("bench", CocoLabelMap.getLabel(14))
        assertTrue(CocoLabelMap.categorize(14) is DetectionCategory.HazardousObstacle)

        // Ordinary objects vs furniture obstacles
        assertEquals("bottle", CocoLabelMap.getLabel(43))
        assertEquals("cup", CocoLabelMap.getLabel(46))
        assertEquals("carrot", CocoLabelMap.getLabel(56))
        assertEquals("chair", CocoLabelMap.getLabel(61))
        assertEquals("couch", CocoLabelMap.getLabel(62))
        assertEquals("potted plant", CocoLabelMap.getLabel(63))
        assertEquals("bed", CocoLabelMap.getLabel(64))
        assertEquals("dining table", CocoLabelMap.getLabel(66))
        assertEquals("tv", CocoLabelMap.getLabel(71))
        assertEquals("laptop", CocoLabelMap.getLabel(72))
        assertEquals("mouse", CocoLabelMap.getLabel(73))
        assertEquals("cell phone", CocoLabelMap.getLabel(76))
        assertEquals("book", CocoLabelMap.getLabel(83))
    }

    @Test
    fun testOtherObjectMapping() {
        val cat = CocoLabelMap.categorize(999)
        assertTrue("Unknown ID should be Other", cat is DetectionCategory.Other)

        val catChair = CocoLabelMap.categorize("chair")
        assertTrue("Chair should be Other", catChair is DetectionCategory.Other)
    }
}
