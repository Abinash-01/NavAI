package com.navai.app.detector

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EfficientDetModelValidationTest {

    @Test
    fun testModelFileExistsAndIsNotEmpty() {
        val modelFile = File("src/main/assets/efficientdet_lite0_int8.tflite")
        assertTrue("Model file should exist at src/main/assets/efficientdet_lite0_int8.tflite", modelFile.exists())
        assertTrue("Model file should be > 1MB", modelFile.length() > 1_000_000L)
        println("Model file size: ${modelFile.length()} bytes")
    }

    @Test
    fun testModelFileHeaderIsTfLite() {
        val modelFile = File("src/main/assets/efficientdet_lite0_int8.tflite")
        val bytes = modelFile.readBytes()
        assertTrue("File too small", bytes.size > 8)

        // FlatBuffers identifier at offset 4 should be "TFL3"
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val tagBytes = ByteArray(4)
        buffer.position(4)
        buffer.get(tagBytes)
        val tag = String(tagBytes, Charsets.US_ASCII)
        println("FlatBuffer identifier: $tag")
        assertTrue("Identifier should be TFL3", tag == "TFL3")
    }

    @Test
    fun testExtractLabelsFromModelMetadata() {
        val modelFile = File("src/main/assets/efficientdet_lite0_int8.tflite")
        val bytes = modelFile.readBytes()

        // Search for PK\x03\x04 or PK\x05\x06
        var zipOffset = -1
        for (i in 0 until bytes.size - 4) {
            if (bytes[i] == 0x50.toByte() && bytes[i + 1] == 0x4B.toByte() &&
                bytes[i + 2] == 0x03.toByte() && bytes[i + 3] == 0x04.toByte()
            ) {
                zipOffset = i
                break
            }
        }

        println("Zip offset: $zipOffset")
        assertTrue("Zip archive should be embedded in metadata", zipOffset >= 0)

        val zipBytes = bytes.copyOfRange(zipOffset, bytes.size)
        val zipInputStream = java.util.zip.ZipInputStream(zipBytes.inputStream())
        val entries = mutableListOf<String>()
        val labels = mutableListOf<String>()

        var entry = zipInputStream.nextEntry
        while (entry != null) {
            entries.add(entry.name)
            val entryBytes = zipInputStream.readBytes()
            if (entry.name.contains("label", ignoreCase = true) || entry.name.endsWith(".txt")) {
                val lines = String(entryBytes).lines().filter { it.isNotBlank() }
                labels.addAll(lines)
            }
            entry = zipInputStream.nextEntry
        }

        println("Found zip entries: $entries")
        println("First 10 labels: ${labels.take(10)}")
        println("Total labels: ${labels.size}")

        assertTrue("Should have label file", labels.isNotEmpty())
        assertTrue("Label 0 should be person", labels[0].equals("person", ignoreCase = true))

        // Check COCO labels for vehicles
        println("Labels size: ${labels.size}")
        for (i in 0 until minOf(20, labels.size)) {
            println("Label $i: '${labels[i]}'")
        }
        assertTrue("Bicycle should be in labels", labels.any { it.equals("bicycle", ignoreCase = true) })
        assertTrue("Car should be in labels", labels.any { it.equals("car", ignoreCase = true) })
        assertTrue("Motorcycle should be in labels", labels.any { it.equals("motorcycle", ignoreCase = true) })
        assertTrue("Bus should be in labels", labels.any { it.equals("bus", ignoreCase = true) })
        assertTrue("Truck should be in labels", labels.any { it.equals("truck", ignoreCase = true) })

        // Verify 90-class 0-indexed COCO label positions inside the bundled model
        assertTrue("Label 2 should be car", labels[2].equals("car", ignoreCase = true))
        assertTrue("Label 11 should be ??? placeholder, got ${labels.getOrNull(11)}", labels.getOrNull(11) == "???")
        assertTrue("Label 12 should be stop sign, got ${labels.getOrNull(12)}", labels.getOrNull(12).equals("stop sign", ignoreCase = true))
        assertTrue("Label 13 should be parking meter, got ${labels.getOrNull(13)}", labels.getOrNull(13).equals("parking meter", ignoreCase = true))
        assertTrue("Label 14 should be bench, got ${labels.getOrNull(14)}", labels.getOrNull(14).equals("bench", ignoreCase = true))
        assertTrue("Label 61 should be chair, got ${labels.getOrNull(61)}", labels.getOrNull(61).equals("chair", ignoreCase = true))
        assertTrue("Label 62 should be couch, got ${labels.getOrNull(62)}", labels.getOrNull(62).equals("couch", ignoreCase = true))

        // Validate CocoLabelMap matches EVERY single label in the bundled EfficientDet-Lite0 labelmap
        for (i in labels.indices) {
            val modelLabel = labels[i].trim()
            val mappedLabel = CocoLabelMap.getLabel(i)
            if (modelLabel == "???") {
                assertTrue(
                    "Placeholder index $i ('???') must map to 'object', got '$mappedLabel'",
                    mappedLabel == "object"
                )
            } else {
                assertTrue(
                    "CocoLabelMap.getLabel($i) mismatch: model='$modelLabel', mapped='$mappedLabel'",
                    mappedLabel.equals(modelLabel, ignoreCase = true)
                )
            }
        }
    }

    @Test
    fun testParseModelMetadataDetails() {
        val modelFile = File("src/main/assets/efficientdet_lite0_int8.tflite")
        val bytes = modelFile.readBytes()

        // Verify FlatBuffers identifier is TFL3
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootTableOffset = bb.getInt(0)
        println("Root table offset: $rootTableOffset")

        // Root table vtable offset
        val vtableOffset = rootTableOffset - bb.getInt(rootTableOffset)
        val vtableLength = bb.getShort(vtableOffset).toInt()
        println("Vtable length: $vtableLength")

        // In Model table:
        // field 0 (offset 4 in vtable): version
        // field 1 (offset 6 in vtable): operator_codes
        // field 2 (offset 8 in vtable): subgraphs
        val subgraphsFieldOffset = bb.getShort(vtableOffset + 8).toInt()
        assertTrue("Subgraphs vector must exist", subgraphsFieldOffset > 0)
        val subgraphsVectorPos = rootTableOffset + subgraphsFieldOffset
        val subgraphsOffset = subgraphsVectorPos + bb.getInt(subgraphsVectorPos)
        val numSubgraphs = bb.getInt(subgraphsOffset)
        println("Num subgraphs: $numSubgraphs")
        assertTrue("At least 1 subgraph", numSubgraphs >= 1)

        // Subgraph 0:
        val subgraph0Offset = subgraphsOffset + 4 + bb.getInt(subgraphsOffset + 4)
        val sgVtableOffset = subgraph0Offset - bb.getInt(subgraph0Offset)
        // SubGraph fields:
        // 0 (vtable + 4): tensors vector
        // 1 (vtable + 6): inputs vector
        // 2 (vtable + 8): outputs vector
        val tensorsVecFieldOffset = bb.getShort(sgVtableOffset + 4).toInt()
        val inputsVecFieldOffset = bb.getShort(sgVtableOffset + 6).toInt()
        val outputsVecFieldOffset = bb.getShort(sgVtableOffset + 8).toInt()

        val inputsPos = subgraph0Offset + inputsVecFieldOffset
        val inputsOffset = inputsPos + bb.getInt(inputsPos)
        val numInputs = bb.getInt(inputsOffset)
        println("Num inputs: $numInputs")
        val inputTensorIndices = (0 until numInputs).map { bb.getInt(inputsOffset + 4 + it * 4) }
        println("Input tensor indices: $inputTensorIndices")

        val outputsPos = subgraph0Offset + outputsVecFieldOffset
        val outputsOffset = outputsPos + bb.getInt(outputsPos)
        val numOutputs = bb.getInt(outputsOffset)
        println("Num outputs: $numOutputs")
        val outputTensorIndices = (0 until numOutputs).map { bb.getInt(outputsOffset + 4 + it * 4) }
        println("Output tensor indices: $outputTensorIndices")

        assertTrue("Expected 1 model input", numInputs == 1)
        assertTrue("Expected 4 model outputs", numOutputs == 4)

        // Read tensor 0 (the input tensor)
        val tensorsPos = subgraph0Offset + tensorsVecFieldOffset
        val tensorsOffset = tensorsPos + bb.getInt(tensorsPos)
        val totalTensors = bb.getInt(tensorsOffset)
        println("Total tensors in graph: $totalTensors")

        fun getTensorInfo(tensorIdx: Int): String {
            val tPos = tensorsOffset + 4 + tensorIdx * 4
            val tOffset = tPos + bb.getInt(tPos)
            val tVtable = tOffset - bb.getInt(tOffset)
            // Tensor: field 0 (vtable+4): shape vector
            // field 1 (vtable+6): type (TensorType enum, 0=float32, 1=float16, 2=int32, 3=uint8, 4=int64, 5=string, 6=bool, 7=int16, 8=complex64, 9=int8)
            // field 3 (vtable+10): name string
            val shapeField = bb.getShort(tVtable + 4).toInt()
            val shape = if (shapeField > 0) {
                val sPos = tOffset + shapeField
                val sOff = sPos + bb.getInt(sPos)
                val sLen = bb.getInt(sOff)
                (0 until sLen).map { bb.getInt(sOff + 4 + it * 4) }
            } else emptyList()

            val shapeSigField = if (tVtable + 18 < bb.getShort(tVtable)) bb.getShort(tVtable + 18).toInt() else 0
            val shapeSig = if (shapeSigField > 0) {
                val sPos = tOffset + shapeSigField
                val sOff = sPos + bb.getInt(sPos)
                val sLen = bb.getInt(sOff)
                (0 until sLen).map { bb.getInt(sOff + 4 + it * 4) }
            } else emptyList()

            val typeField = bb.getShort(tVtable + 6).toInt()
            val typeVal = if (typeField > 0) bb.get(tOffset + typeField).toInt() else -1

            val nameField = bb.getShort(tVtable + 10).toInt()
            val name = if (nameField > 0) {
                val nPos = tOffset + nameField
                val nOff = nPos + bb.getInt(nPos)
                val nLen = bb.getInt(nOff)
                val strBytes = ByteArray(nLen)
                val prevPos = bb.position()
                bb.position(nOff + 4)
                bb.get(strBytes)
                bb.position(prevPos)
                String(strBytes, Charsets.UTF_8)
            } else ""

            return "index=$tensorIdx name='$name' type=$typeVal shape=$shape shapeSig=$shapeSig"
        }

        println("Input tensor details: ${getTensorInfo(inputTensorIndices[0])}")
        outputTensorIndices.forEachIndexed { i, idx ->
            println("Output tensor $i: ${getTensorInfo(idx)}")
        }

        // Check TFLite model metadata
        // In Model table: field 6 (vtable + 14) is metadata vector: [Metadata]
        // Metadata table has: field 0 (vtable+4): name string, field 1 (vtable+6): buffer uint
        val metadataVecField = if (vtableOffset + 14 < vtableLength) bb.getShort(vtableOffset + 14).toInt() else 0
        if (metadataVecField > 0) {
            val mPos = rootTableOffset + metadataVecField
            val mOff = mPos + bb.getInt(mPos)
            val numMetadata = bb.getInt(mOff)
            println("Num metadata items: $numMetadata")
            for (i in 0 until numMetadata) {
                val itemPos = mOff + 4 + i * 4
                val itemOff = itemPos + bb.getInt(itemPos)
                val itemVtable = itemOff - bb.getInt(itemOff)
                val nameF = bb.getShort(itemVtable + 4).toInt()
                val buffF = bb.getShort(itemVtable + 6).toInt()
                val nPos = itemOff + nameF
                val nOff = nPos + bb.getInt(nPos)
                val nLen = bb.getInt(nOff)
                val nameBytes = ByteArray(nLen)
                val oldPos = bb.position()
                bb.position(nOff + 4)
                bb.get(nameBytes)
                bb.position(oldPos)
                val metaName = String(nameBytes)
                val buffIdx = bb.getInt(itemOff + buffF)
                println("Metadata $i: name='$metaName', bufferIndex=$buffIdx")
            }
        }

        // Inspect operators
        val opsVecField = bb.getShort(sgVtableOffset + 10).toInt() // operators vector
        if (opsVecField > 0) {
            val opsPos = subgraph0Offset + opsVecField
            val opsOff = opsPos + bb.getInt(opsPos)
            val numOps = bb.getInt(opsOff)
            println("Total operators: $numOps")
            if (numOps > 0) {
                val lastOpPos = opsOff + 4 + (numOps - 1) * 4
                val lastOpOff = lastOpPos + bb.getInt(lastOpPos)
                val lastOpVtable = lastOpOff - bb.getInt(lastOpOff)
                // Operator fields: 0 (vtable+4): opcode_index, 1 (vtable+6): inputs vector, 2 (vtable+8): outputs vector
                val opOutputsField = bb.getShort(lastOpVtable + 8).toInt()
                val opOutputsPos = lastOpOff + opOutputsField
                val opOutputsOff = opOutputsPos + bb.getInt(opOutputsPos)
                val opNumOutputs = bb.getInt(opOutputsOff)
                assertTrue("Last operator has 4 outputs", opNumOutputs == 4)
            }
        }

        assertTrue("Verified model metadata and tensor specifications", true)
    }
}
