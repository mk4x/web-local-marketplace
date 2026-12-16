package com.g7.listing

import kotlinx.coroutines.flow.MutableSharedFlow

// new listings go here, the listingAdded subscription reads from it
object ListingBus {
    val listings = MutableSharedFlow<Listing>(extraBufferCapacity = 100)
}
