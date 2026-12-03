package com.slereader.core.protocol

import com.slereader.core.model.CardType
import com.slereader.core.model.ChipData
import com.slereader.core.model.ChipInfo
import com.slereader.core.model.SecurityMemory

/**
 * ISO/IEC 7816-10 synchronous card header, manufacturer, IC, and DIR decoder.
 */
object ChipDataDecoder {

    private val protocolDescKeys = mapOf(
        8 to "desc.protocol_serial",
        9 to "desc.protocol_3wire",
        10 to "desc.protocol_2wire",
    )

    private val structureDescKeys = mapOf(
        2 to "desc.structure_general",
    )

    private val dataUnitsDescKeys = mapOf(
        0 to "desc.no_indication",
        1 to "desc.128",
        2 to "desc.256",
        3 to "desc.512",
        4 to "desc.1024",
        5 to "desc.2048",
        6 to "desc.4096",
        15 to "desc.rfu",
    )

    fun decode(
        atr: ByteArray?,
        detectedType: CardType,
        memory: ByteArray,
        securityMemory: SecurityMemory? = null,
    ): ChipInfo {
        val header = mutableListOf<ChipData>()
        val manufacturer = mutableListOf<ChipData>()
        val icInfo = mutableListOf<ChipData>()
        val dirInfo = mutableListOf<ChipData>()

        if (memory.size >= 4) {
            val b0 = memory[0].toInt() and 0xFF
            val b1 = memory[1].toInt() and 0xFF
            val b2 = memory[2].toInt() and 0xFF
            val b3 = memory[3].toInt() and 0xFF

            val proto = (b0 shr 4) and 0x0F
            val struct = b0 and 0x0F
            val readMode = (b1 shr 7) and 0x01
            val dataUnits = (b1 shr 3) and 0x0F
            val unitLen = b1 and 0x07
            val dirRef = b3 and 0x7F

            header += ChipData(
                pos = "B0-H1",
                nameKey = "label.b0_h1_protocol_type",
                value = proto.toString(16).uppercase(),
                descKey = protocolDescKeys[proto] ?: "desc.unknown",
            )
            header += ChipData(
                pos = "B0-H2",
                nameKey = "label.b0_h2_structure",
                value = struct.toHexByte(),
                descKey = structureDescKeys[struct] ?: "desc.unknown",
            )
            header += ChipData(
                pos = "B1-R",
                nameKey = "label.b1_read_mode",
                value = readMode.toString(),
                descKey = if (readMode == 0) "desc.read_to_end" else "desc.read_with_len",
            )
            header += ChipData(
                pos = "B1-N",
                nameKey = "label.b1_num_data_units",
                value = dataUnits.toHexByte(),
                descKey = dataUnitsDescKeys[dataUnits] ?: "desc.greater_4096",
            )
            header += ChipData(
                pos = "B1-L",
                nameKey = "label.b1_len_data_unit",
                value = unitLen.toHexByte(),
                descKey = "desc.bits",
                extraSuffix = "${1 shl unitLen}",
            )
            header += ChipData(
                pos = "B2",
                nameKey = "label.b2_category",
                value = b2.toHexByte(),
            )
            header += ChipData(
                pos = "B3",
                nameKey = "label.b3_dir_data_ref",
                value = dirRef.toHexByte(),
            )
        }

        if (memory.size >= 17) {
            manufacturer += ChipData("B4", "label.b4_manuf_tag", memory[4].toInt().toHexByte())
            manufacturer += ChipData("B5", "label.b5_len_manuf_data", memory[5].toInt().toHexByte())
            manufacturer += ChipData("B6", "label.b6_ic_manuf_id", memory[6].toInt().toHexByte())
            manufacturer += ChipData("B7", "label.b7_ic_type", memory[7].toInt().toHexByte())

            val fabId = memory.copyOfRange(8, 13).toHexString("-")
            val serialNo = memory.copyOfRange(13, 17).toHexString("-")
            icInfo += ChipData("B8-B12", "label.b8_b12_ic_fabr_id", fabId)
            icInfo += ChipData("B13-B16", "label.b13_b16_ic_serial_no", serialNo)
        }

        if (memory.size >= 30) {
            dirInfo += ChipData("B17", "label.b17_app_data_tag", memory[17].toInt().toHexByte())
            dirInfo += ChipData("B18", "label.b18_len_app_template", memory[18].toInt().toHexByte())
            dirInfo += ChipData("B19", "label.b19_tag_of_aid", memory[19].toInt().toHexByte())
            dirInfo += ChipData("B20", "label.b20_len_of_aid", memory[20].toInt().toHexByte())
            dirInfo += ChipData("B21-B26", "label.b21_b26_aid", memory.copyOfRange(21, 27).toHexString("-"))
            dirInfo += ChipData("B27", "label.b27_discretionary_tag", memory[27].toInt().toHexByte())
            dirInfo += ChipData("B28", "label.b28_discretionary_len", memory[28].toInt().toHexByte())
            dirInfo += ChipData("B29", "label.b29_app_per_id", memory[29].toInt().toHexByte())
        }

        return ChipInfo(
            atrHex = atr?.toHexString(" "),
            detectedType = detectedType,
            headerItems = header,
            manufacturerItems = manufacturer,
            icItems = icInfo,
            dirItems = dirInfo,
            securityMemory = securityMemory,
        )
    }
}
