package com.satpro.editor.model

enum class ServiceType {
    TV,
    RADIO
}

enum class Polarity {
    H,
    V
}

data class Satellite(
    val index: Int,
    val name: String,
    val angle: String,
    val lnbFreq: String = "9750/10600"
)

data class Transponder(
    val index: Int,
    val satelliteIndex: Int,
    val frequency: Int,
    val symbolRate: Int,
    val polarity: Polarity
)

data class ChannelService(
    val index: Int,
    val lcn: Int,
    val name: String,
    val satelliteIndex: Int,
    val transponderIndex: Int,
    val serviceId: Int,
    val serviceType: ServiceType = ServiceType.TV,
    val isHd: Boolean = false,
    val isScrambled: Boolean = false,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val isHidden: Boolean = false
)

data class ReceiverDatabase(
    val fileName: String,
    val formatTag: String,
    val rawHeader: ByteArray,
    val satellites: List<Satellite>,
    val transponders: List<Transponder>,
    val services: List<ChannelService>,
    val originalBytes: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReceiverDatabase) return false
        return fileName == other.fileName &&
            satellites == other.satellites &&
            transponders == other.transponders &&
            services == other.services
    }

    override fun hashCode(): Int {
        var result = fileName.hashCode()
        result = 31 * result + satellites.hashCode()
        result = 31 * result + transponders.hashCode()
        result = 31 * result + services.hashCode()
        return result
    }
}
