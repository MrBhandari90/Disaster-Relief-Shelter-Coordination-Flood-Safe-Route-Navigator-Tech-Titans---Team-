package com.resq.emergency.presentation.map

/** [isOpen] is null when the shelter is no longer listed. Unknown beds count as full. */
fun destinationEligible(isOpen: Boolean?, availableBeds: Int?, headcount: Int?): Boolean =
    isOpen == true && (availableBeds ?: 0) >= (headcount ?: 1)
