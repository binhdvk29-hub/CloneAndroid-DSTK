package com.volam.cloneandroid.worker

class SlotWorkerService1 : BaseSlotWorkerService()
class SlotWorkerService2 : BaseSlotWorkerService()
class SlotWorkerService3 : BaseSlotWorkerService()
class SlotWorkerService4 : BaseSlotWorkerService()
class SlotWorkerService5 : BaseSlotWorkerService()
class SlotWorkerService6 : BaseSlotWorkerService()
class SlotWorkerService7 : BaseSlotWorkerService()
class SlotWorkerService8 : BaseSlotWorkerService()

fun slotServiceClassForIndex(slotIndex: Int): Class<out BaseSlotWorkerService> = when (slotIndex) {
    1 -> SlotWorkerService1::class.java
    2 -> SlotWorkerService2::class.java
    3 -> SlotWorkerService3::class.java
    4 -> SlotWorkerService4::class.java
    5 -> SlotWorkerService5::class.java
    6 -> SlotWorkerService6::class.java
    7 -> SlotWorkerService7::class.java
    8 -> SlotWorkerService8::class.java
    else -> throw IllegalArgumentException("Invalid slot index: $slotIndex")
}
