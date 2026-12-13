package com.g7.demo

import com.g7.auth.hashPassword
import com.g7.chat.sendMessage
import com.g7.chat.startConversation
import com.g7.database.jooq.enums.DeliveryOption
import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingInteractionType
import com.g7.database.jooq.enums.ListingKind
import com.g7.db.types.CategoryPath
import com.g7.db.types.EmailAddress
import com.g7.image.ImageFolder
import com.g7.image.ImageStore
import com.g7.listing.NewListing
import com.g7.listing.createListings
import com.g7.recommendation.ListingInteraction
import com.g7.recommendation.recordInteraction
import com.g7.user.NewUser
import com.g7.user.ProfileEdit
import com.g7.user.createUsers
import com.g7.user.editProfiles
import com.g7.user.findUsers
import io.ktor.http.ContentType
import org.jooq.DSLContext
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

private const val USER_COUNT = 30
private const val LISTING_COUNT = 1200
private const val PASSWORD = "password123"
private val imageClient =
    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

private data class Person(
    val first: String,
    val last: String,
)

private data class Item(
    val name: String,
    val description: String,
    val price: Int,
    val tags: List<String>,
)

private data class Collection(
    val category: String,
    val images: List<String>,
    val items: List<Item>,
)

<<<<<<< HEAD
private data class RecommendationPreference(
    val category: String,
    val searchText: String,
    val kind: ListingKind,
)

private fun Person.username() =
    "${first.lowercase().replace("ø", "oe")}_${
        last.lowercase().replace("ø", "oe")
    }"

private val people =
    listOf(
        Person("Anna", "Jensen"),
        Person("Mikkel", "Nielsen"),
        Person("Sofie", "Hansen"),
        Person("Emil", "Pedersen"),
        Person("Freja", "Andersen"),
        Person("Oliver", "Christensen"),
        Person("Clara", "Larsen"),
        Person("William", "Sørensen"),
        Person("Ida", "Rasmussen"),
        Person("Malthe", "Jørgensen"),
        Person("Emma", "Petersen"),
        Person("Lucas", "Madsen"),
        Person("Laura", "Kristensen"),
        Person("Noah", "Olsen"),
        Person("Alma", "Thomsen"),
        Person("Oscar", "Christiansen"),
        Person("Nora", "Poulsen"),
        Person("Victor", "Johansen"),
        Person("Ella", "Møller"),
        Person("August", "Mortensen"),
        Person("Liva", "Knudsen"),
        Person("Carl", "Krogh"),
        Person("Mathilde", "Laursen"),
        Person("Anton", "Berg"),
        Person("Agnes", "Holm"),
        Person("Elias", "Schmidt"),
        Person("Sigrid", "Bruun"),
        Person("Felix", "Winther"),
        Person("Thea", "Bang"),
        Person("Gustav", "Friis"),
    )

private val recommendationPreferences =
    listOf(
        RecommendationPreference("electronics", "laptop", ListingKind.sale),
        RecommendationPreference("furniture", "sofa", ListingKind.sale),
        RecommendationPreference("home", "home", ListingKind.free),
        RecommendationPreference("clothing", "jacket", ListingKind.sale),
        RecommendationPreference("books.fiction", "book", ListingKind.sale),
        RecommendationPreference("vehicles.bikes", "bicycle", ListingKind.sale),
        RecommendationPreference("baby", "baby", ListingKind.free),
        RecommendationPreference(
            "electronics.computers",
            "computer",
            ListingKind.wanted
        ),
        RecommendationPreference("home.kitchen", "kitchen", ListingKind.sale),
        RecommendationPreference("sports", "sports", ListingKind.sale),
        RecommendationPreference(
            "clothing.womens",
            "clothing",
            ListingKind.sale
        ),
        RecommendationPreference("vehicles.cars", "car", ListingKind.wanted),
        RecommendationPreference(
            "electronics.audio",
            "speakers",
            ListingKind.sale
        ),
        RecommendationPreference("books.nonfiction", "book", ListingKind.sale),
        RecommendationPreference("hobbies", "hobby", ListingKind.free),
        RecommendationPreference("home.garden", "garden", ListingKind.sale),
        RecommendationPreference("vehicles", "vehicle", ListingKind.sale),
        RecommendationPreference("clothing.mens", "clothing", ListingKind.sale),
        RecommendationPreference("books.fiction", "novel", ListingKind.sale),
        RecommendationPreference(
            "vehicles.bikes",
            "bicycle",
            ListingKind.trade
        ),
        RecommendationPreference("baby", "baby", ListingKind.sale),
        RecommendationPreference("electronics", "phone", ListingKind.sale),
        RecommendationPreference("furniture", "desk", ListingKind.sale),
        RecommendationPreference("sports", "sports", ListingKind.wanted),
        RecommendationPreference("home.kitchen", "kitchen", ListingKind.free),
        RecommendationPreference(
            "electronics.computers",
            "laptop",
            ListingKind.sale
        ),
        RecommendationPreference("clothing.womens", "dress", ListingKind.free),
        RecommendationPreference("vehicles.cars", "car", ListingKind.sale),
        RecommendationPreference("hobbies", "hobby", ListingKind.trade),
        RecommendationPreference("home.garden", "garden", ListingKind.sale),
    )

private val collections =
    listOf(
        Collection(
            "electronics",
            listOf(
                "https://images.unsplash.com/photo-1496181133206-80ce9b88a853",
                "https://images.unsplash.com/photo-1541807084-5c52b6b3adef",
            ),
            listOf(
                Item(
                    "Lenovo ThinkPad laptop",
                    "Reliable laptop with a bright screen and fresh battery. A few marks on the lid, otherwise tested and ready for study or work.",
                    1800,
                    listOf("laptop", "computer", "study"),
                ),
                Item(
                    "Samsung Galaxy phone",
                    "Unlocked phone in good condition with a clear display and a protective case included.",
                    1400,
                    listOf("phone", "android", "mobile"),
                ),
                Item(
                    "Dell 27 inch monitor",
                    "Sharp external monitor with HDMI and DisplayPort. Works perfectly and includes the original stand.",
                    900,
                    listOf("monitor", "screen", "office"),
                ),
                Item(
                    "Mechanical keyboard",
                    "Quiet mechanical keyboard with Danish layout and detachable USB cable.",
                    450,
                    listOf("keyboard", "gaming", "desk"),
                ),
                Item(
                    "Sony mirrorless camera",
                    "Compact camera body with kit lens, two batteries and a small shoulder bag.",
                    3200,
                    listOf("camera", "photography", "sony"),
                ),
                Item(
                    "Bluetooth bookshelf speakers",
                    "Warm sounding pair of wireless speakers, ideal for a living room or home office.",
                    750,
                    listOf("speakers", "audio", "music"),
                ),
            ),
        ),
        Collection(
            "furniture",
            listOf(
                "https://images.unsplash.com/photo-1555041469-a586c61ea9bc",
                "https://images.unsplash.com/photo-1538688525198-9b88f6f53126",
            ),
            listOf(
                Item(
                    "Grey three-seat sofa",
                    "Comfortable smoke-grey sofa from a pet-free home. It has plenty of life left and separates into two parts for transport.",
                    2200,
                    listOf("sofa", "living room", "home"),
                ),
                Item(
                    "Oak writing desk",
                    "Solid oak desk with two drawers and a clean, simple design. Some light wear from daily use.",
                    1100,
                    listOf("desk", "oak", "office"),
                ),
                Item(
                    "Set of four dining chairs",
                    "Four sturdy dining chairs in natural wood with washable seat covers.",
                    800,
                    listOf("chairs", "dining", "wood"),
                ),
                Item(
                    "Tall white bookcase",
                    "Slim bookcase with five shelves, suitable for a bedroom, hallway or home office.",
                    350,
                    listOf("shelf", "bookcase", "storage"),
                ),
                Item(
                    "Round coffee table",
                    "Light oak coffee table with a low profile and gently rounded edges.",
                    500,
                    listOf("table", "coffee table", "oak"),
                ),
            ),
        ),
        Collection(
            "home",
            listOf(
                "https://images.unsplash.com/photo-1556911220-e15b29be8c8f",
                "https://images.unsplash.com/photo-1600210492486-724fe5c67fb0",
            ),
            listOf(
                Item(
                    "Ceramic table lamp",
                    "Warm white ceramic lamp with linen shade. Works well on a bedside table or sideboard.",
                    250,
                    listOf("lamp", "lighting", "decor"),
                ),
                Item(
                    "Moccamaster coffee machine",
                    "Well cared for coffee machine, descaled regularly and ready for many more mornings.",
                    900,
                    listOf("coffee", "kitchen", "moccamaster"),
                ),
                Item(
                    "Cast iron casserole",
                    "Heavy enamelled cast iron pot suitable for bread, stews and slow cooking.",
                    450,
                    listOf("kitchen", "cooking", "pot"),
                ),
                Item(
                    "Large monstera plant",
                    "Healthy, easy-care monstera in a terracotta pot. It has outgrown its current corner.",
                    300,
                    listOf("plant", "monstera", "indoor"),
                ),
                Item(
                    "Wool rug 160 x 230 cm",
                    "Neutral wool rug with a soft texture and a timeless pattern. From a smoke-free home.",
                    700,
                    listOf("rug", "wool", "interior"),
                ),
            ),
        ),
        Collection(
            "clothing",
            listOf(
                "https://images.unsplash.com/photo-1551488831-00ddcb6c6bd3",
                "https://images.unsplash.com/photo-1523381210434-271e8be1f52b",
            ),
            listOf(
                Item(
                    "Navy wool coat",
                    "Classic wool coat in navy, worn only a handful of times and stored in a garment bag.",
                    650,
                    listOf("coat", "wool", "winter"),
                ),
                Item(
                    "Leather ankle boots",
                    "Black leather ankle boots, EU size 39. Comfortable and in good used condition.",
                    450,
                    listOf("boots", "shoes", "leather"),
                ),
                Item(
                    "Patagonia rain jacket",
                    "Lightweight waterproof shell with hood. Size M and ideal for cycling or hiking.",
                    500,
                    listOf("jacket", "rain", "outdoor"),
                ),
                Item(
                    "Merino wool sweater",
                    "Soft grey merino sweater in size L. No stains or holes, freshly washed.",
                    250,
                    listOf("sweater", "merino", "clothing"),
                ),
                Item(
                    "Canvas weekend bag",
                    "Durable olive canvas bag with leather handles and a separate shoe compartment.",
                    350,
                    listOf("bag", "travel", "canvas"),
                ),
            ),
        ),
        Collection(
            "books",
            listOf(
                "https://images.unsplash.com/photo-1544947950-fa07a98d237f",
                "https://images.unsplash.com/photo-1495446815901-a7297e633e8d",
            ),
            listOf(
                Item(
                    "The complete cookbook",
                    "A practical, well-loved cookbook with recipes for everyday meals and weekend projects.",
                    120,
                    listOf("book", "cooking", "recipes"),
                ),
                Item(
                    "Clean Code",
                    "Paperback programming classic in good condition. A few notes in pencil in the first chapter.",
                    150,
                    listOf("book", "programming", "software"),
                ),
                Item(
                    "Nordic nature guide",
                    "Illustrated guide to common plants and birds found in Denmark and southern Scandinavia.",
                    100,
                    listOf("book", "nature", "denmark"),
                ),
                Item(
                    "Modern architecture annual",
                    "Hardback architecture book with beautiful photographs and project descriptions.",
                    200,
                    listOf("book", "architecture", "design"),
                ),
                Item(
                    "Children's story collection",
                    "Collection of classic bedtime stories with colourful illustrations. Great for a young reader.",
                    80,
                    listOf("book", "children", "stories"),
                ),
            ),
        ),
        Collection(
            "vehicles.bikes",
            listOf(
                "https://images.unsplash.com/photo-1485965120184-e220f721d03e",
                "https://images.unsplash.com/photo-1502744688674-c619d1586c9e",
            ),
            listOf(
                Item(
                    "City bicycle",
                    "Comfortable city bike with seven gears, lights and a rear rack. Recently serviced and ready to ride.",
                    1800,
                    listOf("bike", "city", "cycling"),
                ),
                Item(
                    "Cargo bicycle",
                    "Practical electric cargo bike with sturdy box and rain cover. Battery holds charge well.",
                    10500,
                    listOf("bike", "cargo", "electric"),
                ),
                Item(
                    "Road bike",
                    "Light aluminium road bike with drop handlebars and recently replaced tyres.",
                    3000,
                    listOf("bike", "road", "sport"),
                ),
                Item(
                    "Children's bicycle",
                    "Solid 20-inch children's bike with coaster brake and adjustable saddle.",
                    600,
                    listOf("bike", "children", "cycling"),
                ),
                Item(
                    "Folding bicycle",
                    "Compact folding bike for commuting and train travel. Includes carry bag.",
                    1200,
                    listOf("bike", "folding", "commute"),
                ),
            ),
        ),
        Collection(
            "vehicles",
            listOf(
                "https://images.unsplash.com/photo-1492144534655-ae79c964c9d7",
                "https://images.unsplash.com/photo-1503376780353-7e6692767b70",
            ),
            listOf(
                Item(
                    "Thule roof box",
                    "Large roof box with both keys and mounting hardware. Clean inside and ready for holiday luggage.",
                    1800,
                    listOf("car", "roof box", "travel"),
                ),
                Item(
                    "Rear child seat",
                    "Safe and clean rear-mounted child seat with adjustable footrests.",
                    450,
                    listOf("car", "child seat", "family"),
                ),
                Item(
                    "Winter tyre set",
                    "Four winter tyres on alloy rims, stored indoors between seasons. Please check the measurements.",
                    1600,
                    listOf("car", "tyres", "winter"),
                ),
                Item(
                    "Car cleaning kit",
                    "Complete car care kit with shampoo, interior cleaner, cloths and brushes.",
                    180,
                    listOf("car", "cleaning", "accessories"),
                ),
            ),
        ),
        Collection(
            "home.kitchen",
            listOf(
                "https://images.unsplash.com/photo-1556911220-e15b29be8c8f",
                "https://images.unsplash.com/photo-1556912173-46c336c7fd55",
            ),
            listOf(
                Item(
                    "Bamboo kitchen island",
                    "Compact kitchen island with storage, a solid worktop and wheels.",
                    650,
                    listOf("kitchen", "storage", "island"),
                ),
                Item(
                    "Hand blender set",
                    "Stainless steel hand blender with whisk, beaker and food processor.",
                    300,
                    listOf("kitchen", "blender", "cooking"),
                ),
            ),
        ),
        Collection(
            "home.garden",
            listOf(
                "https://images.unsplash.com/photo-1558904541-efa843a96f01",
                "https://images.unsplash.com/photo-1598902108854-10e335adac99",
            ),
            listOf(
                Item(
                    "Raised garden bed",
                    "Untreated wooden raised bed for herbs, salad or flowers.",
                    250,
                    listOf("garden", "plants", "wood"),
                ),
                Item(
                    "Patio heater",
                    "Electric patio heater with adjustable stand and two heat settings.",
                    700,
                    listOf("garden", "patio", "heater"),
                ),
            ),
        ),
        Collection(
            "electronics.computers",
            listOf(
                "https://images.unsplash.com/photo-1516321318423-f06f85e504b3",
                "https://images.unsplash.com/photo-1496181133206-80ce9b88a853",
            ),
            listOf(
                Item(
                    "USB-C docking station",
                    "Dock with HDMI, Ethernet and multiple USB ports for a laptop.",
                    550,
                    listOf("computer", "dock", "office"),
                ),
                Item(
                    "Wireless mouse",
                    "Ergonomic wireless mouse with quiet clicks and rechargeable battery.",
                    180,
                    listOf("computer", "mouse", "office"),
                ),
            ),
        ),
        Collection(
            "electronics.audio",
            listOf(
                "https://images.unsplash.com/photo-1505740420928-5e560c06d30e",
                "https://images.unsplash.com/photo-1484704849700-f032a568e944",
            ),
            listOf(
                Item(
                    "Noise cancelling headphones",
                    "Over-ear headphones with active noise cancellation and travel case.",
                    900,
                    listOf("audio", "headphones", "music"),
                ),
                Item(
                    "Compact turntable",
                    "Simple belt-drive turntable with built-in preamp and dust cover.",
                    800,
                    listOf("audio", "vinyl", "music"),
                ),
            ),
        ),
        Collection(
            "clothing.mens",
            listOf(
                "https://images.unsplash.com/photo-1488161628813-04466f872be2",
                "https://images.unsplash.com/photo-1515886657613-9f3515b0c78f",
            ),
            listOf(
                Item(
                    "Cotton overshirt",
                    "Heavy cotton overshirt in olive green, size M, worn a few times.",
                    280,
                    listOf("menswear", "shirt", "cotton"),
                ),
                Item(
                    "Leather belt",
                    "Full-grain brown leather belt with a simple brass buckle.",
                    160,
                    listOf("menswear", "belt", "leather"),
                ),
            ),
        ),
        Collection(
            "clothing.womens",
            listOf(
                "https://images.unsplash.com/photo-1483985988355-763728e1935b",
                "https://images.unsplash.com/photo-1490481651871-ab68de25d43d",
            ),
            listOf(
                Item(
                    "Linen summer dress",
                    "Light linen dress in a muted blue colour, size 38.",
                    300,
                    listOf("womenswear", "dress", "linen"),
                ),
                Item(
                    "Crossbody leather bag",
                    "Small black leather bag with adjustable strap and inner pocket.",
                    400,
                    listOf("womenswear", "bag", "leather"),
                ),
            ),
        ),
        Collection(
            "books.fiction",
            listOf(
                "https://images.unsplash.com/photo-1512820790803-83ca734da794",
                "https://images.unsplash.com/photo-1519682337058-a94d519337bc",
            ),
            listOf(
                Item(
                    "Scandinavian crime novel set",
                    "Five popular Scandinavian crime novels in matching paperback editions.",
                    220,
                    listOf("books", "fiction", "crime"),
                ),
                Item(
                    "Contemporary fiction bundle",
                    "A thoughtful bundle of recent contemporary novels in good condition.",
                    180,
                    listOf("books", "fiction", "novels"),
                ),
            ),
        ),
        Collection(
            "books.nonfiction",
            listOf(
                "https://images.unsplash.com/photo-1495446815901-a7297e633e8d",
                "https://images.unsplash.com/photo-1532012197267-da84d127e765",
            ),
            listOf(
                Item(
                    "Introduction to psychology",
                    "University textbook with clear diagrams and only light highlighting.",
                    250,
                    listOf("books", "psychology", "textbook"),
                ),
                Item(
                    "History of Denmark",
                    "Illustrated hardback overview of Danish history from early settlements.",
                    180,
                    listOf("books", "history", "denmark"),
                ),
            ),
        ),
        Collection(
            "vehicles.cars",
            listOf(
                "https://images.unsplash.com/photo-1492144534655-ae79c964c9d7",
                "https://images.unsplash.com/photo-1503376780353-7e6692767b70",
            ),
            listOf(
                Item(
                    "Roof rack cross bars",
                    "Universal aluminium cross bars with locks and mounting instructions.",
                    600,
                    listOf("car", "roof rack", "travel"),
                ),
                Item(
                    "Portable jump starter",
                    "Compact jump starter for cars with USB charging and work light.",
                    450,
                    listOf("car", "tools", "battery"),
                ),
            ),
        ),
        Collection(
            "sports",
            listOf(
                "https://images.unsplash.com/photo-1517836357463-d25dfeac3438",
                "https://images.unsplash.com/photo-1552674605-db6ffd4facb5",
            ),
            listOf(
                Item(
                    "Adjustable dumbbells",
                    "Pair of adjustable dumbbells with storage tray for home workouts.",
                    700,
                    listOf("sports", "fitness", "weights"),
                ),
                Item(
                    "Hiking backpack",
                    "Comfortable 35-litre hiking backpack with rain cover and hip belt.",
                    500,
                    listOf("sports", "hiking", "backpack"),
                ),
            ),
        ),
        Collection(
            "hobbies",
            listOf(
                "https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f",
                "https://images.unsplash.com/photo-1513364776144-60967b0f800f",
            ),
            listOf(
                Item(
                    "Watercolour painting set",
                    "Beginner watercolour set with brushes, palette and cold-press paper.",
                    220,
                    listOf("hobby", "painting", "art"),
                ),
                Item(
                    "Acoustic guitar",
                    "Full-size acoustic guitar with gig bag, tuner and spare strings.",
                    900,
                    listOf("hobby", "guitar", "music"),
                ),
            ),
        ),
        Collection(
            "baby",
            listOf(
                "https://images.unsplash.com/photo-1519689680058-324335c77eba",
                "https://images.unsplash.com/photo-1544126592-807ade215a0b",
            ),
            listOf(
                Item(
                    "Wooden high chair",
                    "Adjustable wooden high chair with tray and washable cushion.",
                    450,
                    listOf("baby", "high chair", "family"),
                ),
                Item(
                    "Baby carrier",
                    "Ergonomic baby carrier with adjustable straps and newborn insert.",
                    350,
                    listOf("baby", "carrier", "family"),
                ),
            ),
        ),
    )

fun seedDemoData(
    db: DSLContext,
    store: ImageStore,
) {
    check(people.size == USER_COUNT)
    check(recommendationPreferences.size == USER_COUNT)
    seedCategories(db)
    val imageCache = mutableMapOf<String, String?>()
    val failedImageUrls = mutableSetOf<String>()
    val users =
        people.mapIndexed { index, person ->
            val username = person.username()
            NewUser(
                EmailAddress("$username@example.test"),
                "${person.first} ${person.last}",
                locale = "da-dk",
                lon = 10.35 + index % 6 * .015,
                lat = 55.39 + index % 5 * .012,
                id =
                    UUID.nameUUIDFromBytes(
                        "demo-user-$username".toByteArray(),
                    ),
            )
        }
    val missingUsers =
        users.filterNot { db.exists("select 1 from users where id = ?", it.id) }
    db.createUsers(missingUsers)
    val passwordHash = hashPassword(PASSWORD)
    val usernames =
        users.associateBy(
            { it.id },
            {
                it.displayName
                    .lowercase()
                    .replace("ø", "oe")
                    .replace(' ', '_')
            },
        )
    users.forEach { user ->
        db.execute(
            """
                insert into user_credentials (user_id, username, password_hash)
                values (?, ?, ?)
                on conflict (user_id) do nothing
            """.trimIndent(),
            user.id,
            usernames.getValue(user.id),
            passwordHash,
        )
    }
    val profiles = db.findUsers(users.map { it.id })
    val preferencesByUserId =
        users
            .mapIndexed { index, user -> user.id to recommendationPreferences[index] }
            .toMap()
    val avatars =
        profiles.associate { (val id, val avatarUrl) ->
            val imageNumber = users.indexOfFirst { it.id == id } + 1
            val imageUrl = "https://i.pravatar.cc/256?img=$imageNumber"
            id to (
                    avatarUrl
                        ?: downloadCached(
                            store,
                            imageCache,
                            failedImageUrls,
                            "avatars",
                            imageUrl,
                        )
                    )
        }
    db.editProfiles(
        profiles.mapNotNull { profile ->
            val preference = checkNotNull(preferencesByUserId[profile.id])
            val bio =
                """
                    Friendly local seller who values clear communication fair prices and smooth handovers.

                    Recommendation preference:
                      category: ${preference.category}
                      searchText: ${preference.searchText}
                      kind: ${preference.kind.literal}
                """.trimIndent()
            if (bio == profile.bio && profile.avatarUrl != null) {
                null
            } else {
                ProfileEdit(
                    profile.id,
                    profile.version,
                    bio = bio.takeIf { it != profile.bio },
                    avatarUrl =
                        profile.avatarUrl ?: avatars.getValue(profile.id),
                )
            }
        },
    )
    val listings =
        (0 until LISTING_COUNT).map { index ->
            val collection = collections[index % collections.size]
            val item = collection.items[index % collection.items.size]
            val seller = users[(index * 7) % users.size]
            val kind =
                when {
                    index % 29 == 0 -> ListingKind.free
                    index % 37 == 0 -> ListingKind.wanted
                    index % 41 == 0 -> ListingKind.trade
                    else -> ListingKind.sale
                }
            val price =
                if (kind == ListingKind.free) {
                    null
                } else {
                    BigDecimal(item.price + index % 5 * 25)
                }
            val title =
                if (kind == ListingKind.wanted) {
                    "Looking for ${item.name.lowercase()}"
                } else {
                    item.name
                }
            NewListing(
                seller.id,
                title,
                CategoryPath.parse(collection.category),
                10.34 + index % 13 * .008,
                55.39 + index % 11 * .006,
                "Odense",
                price,
                description =
                    "${item.description} Pickup in Odense or nearby. " +
                            "Message me if you would like more details.",
                tags = item.tags,
                imageUrls =
                    listOfNotNull(
                        downloadCached(
                            store,
                            imageCache,
                            failedImageUrls,
                            "listings",
                            listingImageUrl(
                                collection.images[
                                    index % collection.images.size,
                                ],
                            ),
                        ),
                    ),
                kind = kind,
                condition =
                    if (kind == ListingKind.wanted) {
                        null
                    } else {
                        ListingCondition.entries[
                            index %
                                    ListingCondition.entries.size,
                        ]
                    },
                negotiable = kind == ListingKind.sale && index % 3 == 0,
                delivery =
                    if (index % 4 == 0) {
                        listOf(
                            DeliveryOption.pickup,
                            DeliveryOption.local_delivery,
                        )
                    } else {
                        listOf(DeliveryOption.pickup)
                    },
                postalCode = "5000",
                id =
                    UUID.nameUUIDFromBytes(
                        "demo-listing-$index".toByteArray(),
                    ),
            )
        }
    val missingListings =
        listings.filterNot {
            db.exists(
                "select 1 from listings where id = ?",
                it.id,
            )
        }
    db.createListings(missingListings)
    users.forEachIndexed { userIndex, user ->
        val preference = recommendationPreferences[userIndex]
        val preferredCategory = CategoryPath.parse(preference.category)
        val userListings =
            listings
                .filter { (val sellerId, val category) ->
                    sellerId != user.id &&
                            category.toString() == preferredCategory.toString()
                }.take(8)
        userListings.forEachIndexed { listingIndex, listing ->
            if (!db.exists(
                    """
                        select 1 from listing_interactions
                        where user_id = ? and listing_id = ? and event_type = ?
                    """.trimIndent(),
                    user.id,
                    listing.id,
                    ListingInteractionType.view,
                )
            ) {
                db.recordInteraction(
                    ListingInteraction(
                        user.id,
                        ListingInteractionType.view,
                        listing.id,
                    ),
                )
            }
            if (listingIndex % 2 == userIndex % 2 &&
                !db.exists(
                    """
                        select 1 from listing_interactions
                        where user_id = ? and listing_id = ? and event_type = ?
                    """.trimIndent(),
                    user.id,
                    listing.id,
                    ListingInteractionType.impression,
                )
            ) {
                db.recordInteraction(
                    ListingInteraction(
                        user.id,
                        ListingInteractionType.impression,
                        listing.id,
                    ),
                )
            }
        }
        val searchText = preference.searchText
        if (!db.exists(
                """
                    select 1 from listing_interactions
                    where user_id = ?
                      and event_type = ?
                      and search_text = ?
                      and search_category = cast(? as category_path)
                      and search_kind = ?
                """.trimIndent(),
                user.id,
                ListingInteractionType.search,
                searchText,
                preference.category,
                preference.kind,
            )
        ) {
            db.recordInteraction(
                ListingInteraction(
                    user.id,
                    ListingInteractionType.search,
                    text = searchText,
                    category = preferredCategory,
                    kind = preference.kind,
                ),
            )
        }
    }
    seedConversations(db, users, listings)
    if (failedImageUrls.isNotEmpty()) {
        System.err.println(
            "Demo data image requests failed: ${failedImageUrls.size}",
        )
    }
}

private fun seedCategories(db: DSLContext) {
    db.execute(
        """
            insert into categories (path, label)
            values
                ('sports', 'Sports'),
                ('hobbies', 'Hobbies'),
                ('baby', 'Baby'),
                ('home.kitchen', 'Kitchen'),
                ('home.garden', 'Garden'),
                ('home.tools', 'Tools'),
                ('electronics.computers', 'Computers'),
                ('electronics.audio', 'Audio'),
                ('clothing.mens', 'Mens clothing'),
                ('clothing.womens', 'Womens clothing'),
                ('books.fiction', 'Fiction'),
                ('books.nonfiction', 'Non-fiction'),
                ('vehicles.cars', 'Cars'),
                ('vehicles.motorcycles', 'Motorcycles'),
                ('vehicles.parts', 'Vehicle parts')
            on conflict do nothing
        """.trimIndent(),
    )
}

private fun DSLContext.exists(
    sql: String,
    vararg args: Any?,
): Boolean = fetchOptional(sql, *args).isPresent

private fun download(
    store: ImageStore,
    folder: String,
    url: String,
): String {
    val request =
        HttpRequest
            .newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "local-marketplace-demo-seeder")
            .GET()
            .build()
    val response =
        imageClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
    check(response.statusCode() in 200..299) {
        "Could not download demo image $url: HTTP ${response.statusCode()}"
    }
    val bytes = response.body()
    check(bytes.isNotEmpty()) { "Demo image $url was empty" }
    return store.save(
        ImageFolder.parse(folder)!!,
        ContentType.Image.JPEG,
        bytes.inputStream(),
        bytes.size.toLong(),
    )
}

private fun listingImageUrl(baseUrl: String): String =
    "$baseUrl?auto=format&fit=crop&w=1200&h=900&q=80"

private fun downloadCached(
    cacheStore: ImageStore,
    cache: MutableMap<String, String?>,
    failures: MutableSet<String>,
    folder: String,
    url: String,
): String? {
    if (cache.containsKey(url)) return cache[url]
    return try {
        download(cacheStore, folder, url).also { cache[url] = it }
    } catch (error: Exception) {
        failures += url
        cache[url] = null
        System.err.println(
            "Demo data image request failed for $url: ${error.message}",
        )
        null
    }
}

private fun seedConversations(
    db: DSLContext,
    users: List<NewUser>,
    listings: List<NewListing>,
) {
    users.take(20).forEachIndexed { index, buyer ->
        val listing =
            generateSequence(index) { it + 1 }
                .map { listings[it % listings.size] }
                .first { it.sellerId != buyer.id }
        val existing =
            db
                .fetchOptional(
                    """
                        select id
                        from conversations
                        where listing_id = ? and buyer_id = ?
                    """.trimIndent(),
                    listing.id,
                    buyer.id,
                ).orElse(null)
        if (existing == null) {
            val conversationId =
                db.startConversation(
                    listing.id,
                    buyer.id,
                    "Hi, is the ${listing.title.lowercase()} still available?",
                )
            db.sendMessage(
                conversationId,
                listing.sellerId,
                "Hi! Yes, it is still available.",
            )
            db.sendMessage(
                conversationId,
                buyer.id,
                "Great, I can collect it in Odense this week.",
            )
            db.sendMessage(
                conversationId,
                listing.sellerId,
                "That works for me. Let me know which day suits you.",
            )
            if (index % 3 == 0) {
                db.execute(
                    """
                        update conversations
                        set buyer_last_read_at = (
                            select max(created_at)
                            from messages
                            where conversation_id = ? and sender_id = ?
                        ), seller_last_read_at = (
                            select max(created_at)
                            from messages
                            where conversation_id = ? and sender_id = ?
                        )
                        where id = ?
                    """.trimIndent(),
                    conversationId,
                    buyer.id,
                    conversationId,
                    listing.sellerId,
||||||| parent of 2d387fb (squash)
=======
private fun Person.username() =
    "${first.lowercase().replace("ø", "oe")}_${
        last.lowercase().replace("ø", "oe")
    }"

private val people =
    listOf(
        Person("Anna", "Jensen"),
        Person("Mikkel", "Nielsen"),
        Person("Sofie", "Hansen"),
        Person("Emil", "Pedersen"),
        Person("Freja", "Andersen"),
        Person("Oliver", "Christensen"),
        Person("Clara", "Larsen"),
        Person("William", "Sørensen"),
        Person("Ida", "Rasmussen"),
        Person("Malthe", "Jørgensen"),
        Person("Emma", "Petersen"),
        Person("Lucas", "Madsen"),
        Person("Laura", "Kristensen"),
        Person("Noah", "Olsen"),
        Person("Alma", "Thomsen"),
        Person("Oscar", "Christiansen"),
        Person("Nora", "Poulsen"),
        Person("Victor", "Johansen"),
        Person("Ella", "Møller"),
        Person("August", "Mortensen"),
        Person("Liva", "Knudsen"),
        Person("Carl", "Krogh"),
        Person("Mathilde", "Laursen"),
        Person("Anton", "Berg"),
        Person("Agnes", "Holm"),
        Person("Elias", "Schmidt"),
        Person("Sigrid", "Bruun"),
        Person("Felix", "Winther"),
        Person("Thea", "Bang"),
        Person("Gustav", "Friis"),
    )

private val collections =
    listOf(
        Collection(
            "electronics",
            listOf(
                "https://images.unsplash.com/photo-1496181133206-80ce9b88a853",
                "https://images.unsplash.com/photo-1541807084-5c52b6b3adef",
            ),
            listOf(
                Item(
                    "Lenovo ThinkPad laptop",
                    "Reliable laptop with a bright screen and fresh battery. A few marks on the lid, otherwise tested and ready for study or work.",
                    1800,
                    listOf("laptop", "computer", "study"),
                ),
                Item(
                    "Samsung Galaxy phone",
                    "Unlocked phone in good condition with a clear display and a protective case included.",
                    1400,
                    listOf("phone", "android", "mobile"),
                ),
                Item(
                    "Dell 27 inch monitor",
                    "Sharp external monitor with HDMI and DisplayPort. Works perfectly and includes the original stand.",
                    900,
                    listOf("monitor", "screen", "office"),
                ),
                Item(
                    "Mechanical keyboard",
                    "Quiet mechanical keyboard with Danish layout and detachable USB cable.",
                    450,
                    listOf("keyboard", "gaming", "desk"),
                ),
                Item(
                    "Sony mirrorless camera",
                    "Compact camera body with kit lens, two batteries and a small shoulder bag.",
                    3200,
                    listOf("camera", "photography", "sony"),
                ),
                Item(
                    "Bluetooth bookshelf speakers",
                    "Warm sounding pair of wireless speakers, ideal for a living room or home office.",
                    750,
                    listOf("speakers", "audio", "music"),
                ),
            ),
        ),
        Collection(
            "furniture",
            listOf(
                "https://images.unsplash.com/photo-1555041469-a586c61ea9bc",
                "https://images.unsplash.com/photo-1538688525198-9b88f6f53126",
            ),
            listOf(
                Item(
                    "Grey three-seat sofa",
                    "Comfortable smoke-grey sofa from a pet-free home. It has plenty of life left and separates into two parts for transport.",
                    2200,
                    listOf("sofa", "living room", "home"),
                ),
                Item(
                    "Oak writing desk",
                    "Solid oak desk with two drawers and a clean, simple design. Some light wear from daily use.",
                    1100,
                    listOf("desk", "oak", "office"),
                ),
                Item(
                    "Set of four dining chairs",
                    "Four sturdy dining chairs in natural wood with washable seat covers.",
                    800,
                    listOf("chairs", "dining", "wood"),
                ),
                Item(
                    "Tall white bookcase",
                    "Slim bookcase with five shelves, suitable for a bedroom, hallway or home office.",
                    350,
                    listOf("shelf", "bookcase", "storage"),
                ),
                Item(
                    "Round coffee table",
                    "Light oak coffee table with a low profile and gently rounded edges.",
                    500,
                    listOf("table", "coffee table", "oak"),
                ),
            ),
        ),
        Collection(
            "home",
            listOf(
                "https://images.unsplash.com/photo-1556911220-e15b29be8c8f",
                "https://images.unsplash.com/photo-1600210492486-724fe5c67fb0",
            ),
            listOf(
                Item(
                    "Ceramic table lamp",
                    "Warm white ceramic lamp with linen shade. Works well on a bedside table or sideboard.",
                    250,
                    listOf("lamp", "lighting", "decor"),
                ),
                Item(
                    "Moccamaster coffee machine",
                    "Well cared for coffee machine, descaled regularly and ready for many more mornings.",
                    900,
                    listOf("coffee", "kitchen", "moccamaster"),
                ),
                Item(
                    "Cast iron casserole",
                    "Heavy enamelled cast iron pot suitable for bread, stews and slow cooking.",
                    450,
                    listOf("kitchen", "cooking", "pot"),
                ),
                Item(
                    "Large monstera plant",
                    "Healthy, easy-care monstera in a terracotta pot. It has outgrown its current corner.",
                    300,
                    listOf("plant", "monstera", "indoor"),
                ),
                Item(
                    "Wool rug 160 x 230 cm",
                    "Neutral wool rug with a soft texture and a timeless pattern. From a smoke-free home.",
                    700,
                    listOf("rug", "wool", "interior"),
                ),
            ),
        ),
        Collection(
            "clothing",
            listOf(
                "https://images.unsplash.com/photo-1551488831-00ddcb6c6bd3",
                "https://images.unsplash.com/photo-1523381210434-271e8be1f52b",
            ),
            listOf(
                Item(
                    "Navy wool coat",
                    "Classic wool coat in navy, worn only a handful of times and stored in a garment bag.",
                    650,
                    listOf("coat", "wool", "winter"),
                ),
                Item(
                    "Leather ankle boots",
                    "Black leather ankle boots, EU size 39. Comfortable and in good used condition.",
                    450,
                    listOf("boots", "shoes", "leather"),
                ),
                Item(
                    "Patagonia rain jacket",
                    "Lightweight waterproof shell with hood. Size M and ideal for cycling or hiking.",
                    500,
                    listOf("jacket", "rain", "outdoor"),
                ),
                Item(
                    "Merino wool sweater",
                    "Soft grey merino sweater in size L. No stains or holes, freshly washed.",
                    250,
                    listOf("sweater", "merino", "clothing"),
                ),
                Item(
                    "Canvas weekend bag",
                    "Durable olive canvas bag with leather handles and a separate shoe compartment.",
                    350,
                    listOf("bag", "travel", "canvas"),
                ),
            ),
        ),
        Collection(
            "books",
            listOf(
                "https://images.unsplash.com/photo-1544947950-fa07a98d237f",
                "https://images.unsplash.com/photo-1495446815901-a7297e633e8d",
            ),
            listOf(
                Item(
                    "The complete cookbook",
                    "A practical, well-loved cookbook with recipes for everyday meals and weekend projects.",
                    120,
                    listOf("book", "cooking", "recipes"),
                ),
                Item(
                    "Clean Code",
                    "Paperback programming classic in good condition. A few notes in pencil in the first chapter.",
                    150,
                    listOf("book", "programming", "software"),
                ),
                Item(
                    "Nordic nature guide",
                    "Illustrated guide to common plants and birds found in Denmark and southern Scandinavia.",
                    100,
                    listOf("book", "nature", "denmark"),
                ),
                Item(
                    "Modern architecture annual",
                    "Hardback architecture book with beautiful photographs and project descriptions.",
                    200,
                    listOf("book", "architecture", "design"),
                ),
                Item(
                    "Children's story collection",
                    "Collection of classic bedtime stories with colourful illustrations. Great for a young reader.",
                    80,
                    listOf("book", "children", "stories"),
                ),
            ),
        ),
        Collection(
            "vehicles.bikes",
            listOf(
                "https://images.unsplash.com/photo-1485965120184-e220f721d03e",
                "https://images.unsplash.com/photo-1502744688674-c619d1586c9e",
            ),
            listOf(
                Item(
                    "City bicycle",
                    "Comfortable city bike with seven gears, lights and a rear rack. Recently serviced and ready to ride.",
                    1800,
                    listOf("bike", "city", "cycling"),
                ),
                Item(
                    "Cargo bicycle",
                    "Practical electric cargo bike with sturdy box and rain cover. Battery holds charge well.",
                    10500,
                    listOf("bike", "cargo", "electric"),
                ),
                Item(
                    "Road bike",
                    "Light aluminium road bike with drop handlebars and recently replaced tyres.",
                    3000,
                    listOf("bike", "road", "sport"),
                ),
                Item(
                    "Children's bicycle",
                    "Solid 20-inch children's bike with coaster brake and adjustable saddle.",
                    600,
                    listOf("bike", "children", "cycling"),
                ),
                Item(
                    "Folding bicycle",
                    "Compact folding bike for commuting and train travel. Includes carry bag.",
                    1200,
                    listOf("bike", "folding", "commute"),
                ),
            ),
        ),
        Collection(
            "vehicles",
            listOf(
                "https://images.unsplash.com/photo-1492144534655-ae79c964c9d7",
                "https://images.unsplash.com/photo-1503376780353-7e6692767b70",
            ),
            listOf(
                Item(
                    "Thule roof box",
                    "Large roof box with both keys and mounting hardware. Clean inside and ready for holiday luggage.",
                    1800,
                    listOf("car", "roof box", "travel"),
                ),
                Item(
                    "Rear child seat",
                    "Safe and clean rear-mounted child seat with adjustable footrests.",
                    450,
                    listOf("car", "child seat", "family"),
                ),
                Item(
                    "Winter tyre set",
                    "Four winter tyres on alloy rims, stored indoors between seasons. Please check the measurements.",
                    1600,
                    listOf("car", "tyres", "winter"),
                ),
                Item(
                    "Car cleaning kit",
                    "Complete car care kit with shampoo, interior cleaner, cloths and brushes.",
                    180,
                    listOf("car", "cleaning", "accessories"),
                ),
            ),
        ),
        Collection(
            "home.kitchen",
            listOf(
                "https://images.unsplash.com/photo-1556911220-e15b29be8c8f",
                "https://images.unsplash.com/photo-1556912173-46c336c7fd55",
            ),
            listOf(
                Item(
                    "Bamboo kitchen island",
                    "Compact kitchen island with storage, a solid worktop and wheels.",
                    650,
                    listOf("kitchen", "storage", "island"),
                ),
                Item(
                    "Hand blender set",
                    "Stainless steel hand blender with whisk, beaker and food processor.",
                    300,
                    listOf("kitchen", "blender", "cooking"),
                ),
            ),
        ),
        Collection(
            "home.garden",
            listOf(
                "https://images.unsplash.com/photo-1558904541-efa843a96f01",
                "https://images.unsplash.com/photo-1598902108854-10e335adac99",
            ),
            listOf(
                Item(
                    "Raised garden bed",
                    "Untreated wooden raised bed for herbs, salad or flowers.",
                    250,
                    listOf("garden", "plants", "wood"),
                ),
                Item(
                    "Patio heater",
                    "Electric patio heater with adjustable stand and two heat settings.",
                    700,
                    listOf("garden", "patio", "heater"),
                ),
            ),
        ),
        Collection(
            "electronics.computers",
            listOf(
                "https://images.unsplash.com/photo-1516321318423-f06f85e504b3",
                "https://images.unsplash.com/photo-1496181133206-80ce9b88a853",
            ),
            listOf(
                Item(
                    "USB-C docking station",
                    "Dock with HDMI, Ethernet and multiple USB ports for a laptop.",
                    550,
                    listOf("computer", "dock", "office"),
                ),
                Item(
                    "Wireless mouse",
                    "Ergonomic wireless mouse with quiet clicks and rechargeable battery.",
                    180,
                    listOf("computer", "mouse", "office"),
                ),
            ),
        ),
        Collection(
            "electronics.audio",
            listOf(
                "https://images.unsplash.com/photo-1505740420928-5e560c06d30e",
                "https://images.unsplash.com/photo-1484704849700-f032a568e944",
            ),
            listOf(
                Item(
                    "Noise cancelling headphones",
                    "Over-ear headphones with active noise cancellation and travel case.",
                    900,
                    listOf("audio", "headphones", "music"),
                ),
                Item(
                    "Compact turntable",
                    "Simple belt-drive turntable with built-in preamp and dust cover.",
                    800,
                    listOf("audio", "vinyl", "music"),
                ),
            ),
        ),
        Collection(
            "clothing.mens",
            listOf(
                "https://images.unsplash.com/photo-1488161628813-04466f872be2",
                "https://images.unsplash.com/photo-1515886657613-9f3515b0c78f",
            ),
            listOf(
                Item(
                    "Cotton overshirt",
                    "Heavy cotton overshirt in olive green, size M, worn a few times.",
                    280,
                    listOf("menswear", "shirt", "cotton"),
                ),
                Item(
                    "Leather belt",
                    "Full-grain brown leather belt with a simple brass buckle.",
                    160,
                    listOf("menswear", "belt", "leather"),
                ),
            ),
        ),
        Collection(
            "clothing.womens",
            listOf(
                "https://images.unsplash.com/photo-1483985988355-763728e1935b",
                "https://images.unsplash.com/photo-1490481651871-ab68de25d43d",
            ),
            listOf(
                Item(
                    "Linen summer dress",
                    "Light linen dress in a muted blue colour, size 38.",
                    300,
                    listOf("womenswear", "dress", "linen"),
                ),
                Item(
                    "Crossbody leather bag",
                    "Small black leather bag with adjustable strap and inner pocket.",
                    400,
                    listOf("womenswear", "bag", "leather"),
                ),
            ),
        ),
        Collection(
            "books.fiction",
            listOf(
                "https://images.unsplash.com/photo-1512820790803-83ca734da794",
                "https://images.unsplash.com/photo-1519682337058-a94d519337bc",
            ),
            listOf(
                Item(
                    "Scandinavian crime novel set",
                    "Five popular Scandinavian crime novels in matching paperback editions.",
                    220,
                    listOf("books", "fiction", "crime"),
                ),
                Item(
                    "Contemporary fiction bundle",
                    "A thoughtful bundle of recent contemporary novels in good condition.",
                    180,
                    listOf("books", "fiction", "novels"),
                ),
            ),
        ),
        Collection(
            "books.nonfiction",
            listOf(
                "https://images.unsplash.com/photo-1495446815901-a7297e633e8d",
                "https://images.unsplash.com/photo-1532012197267-da84d127e765",
            ),
            listOf(
                Item(
                    "Introduction to psychology",
                    "University textbook with clear diagrams and only light highlighting.",
                    250,
                    listOf("books", "psychology", "textbook"),
                ),
                Item(
                    "History of Denmark",
                    "Illustrated hardback overview of Danish history from early settlements.",
                    180,
                    listOf("books", "history", "denmark"),
                ),
            ),
        ),
        Collection(
            "vehicles.cars",
            listOf(
                "https://images.unsplash.com/photo-1492144534655-ae79c964c9d7",
                "https://images.unsplash.com/photo-1503376780353-7e6692767b70",
            ),
            listOf(
                Item(
                    "Roof rack cross bars",
                    "Universal aluminium cross bars with locks and mounting instructions.",
                    600,
                    listOf("car", "roof rack", "travel"),
                ),
                Item(
                    "Portable jump starter",
                    "Compact jump starter for cars with USB charging and work light.",
                    450,
                    listOf("car", "tools", "battery"),
                ),
            ),
        ),
        Collection(
            "sports",
            listOf(
                "https://images.unsplash.com/photo-1517836357463-d25dfeac3438",
                "https://images.unsplash.com/photo-1552674605-db6ffd4facb5",
            ),
            listOf(
                Item(
                    "Adjustable dumbbells",
                    "Pair of adjustable dumbbells with storage tray for home workouts.",
                    700,
                    listOf("sports", "fitness", "weights"),
                ),
                Item(
                    "Hiking backpack",
                    "Comfortable 35-litre hiking backpack with rain cover and hip belt.",
                    500,
                    listOf("sports", "hiking", "backpack"),
                ),
            ),
        ),
        Collection(
            "hobbies",
            listOf(
                "https://images.unsplash.com/photo-1526170375885-4d8ecf77b99f",
                "https://images.unsplash.com/photo-1513364776144-60967b0f800f",
            ),
            listOf(
                Item(
                    "Watercolour painting set",
                    "Beginner watercolour set with brushes, palette and cold-press paper.",
                    220,
                    listOf("hobby", "painting", "art"),
                ),
                Item(
                    "Acoustic guitar",
                    "Full-size acoustic guitar with gig bag, tuner and spare strings.",
                    900,
                    listOf("hobby", "guitar", "music"),
                ),
            ),
        ),
        Collection(
            "baby",
            listOf(
                "https://images.unsplash.com/photo-1519689680058-324335c77eba",
                "https://images.unsplash.com/photo-1544126592-807ade215a0b",
            ),
            listOf(
                Item(
                    "Wooden high chair",
                    "Adjustable wooden high chair with tray and washable cushion.",
                    450,
                    listOf("baby", "high chair", "family"),
                ),
                Item(
                    "Baby carrier",
                    "Ergonomic baby carrier with adjustable straps and newborn insert.",
                    350,
                    listOf("baby", "carrier", "family"),
                ),
            ),
        ),
    )

fun seedDemoData(
    db: DSLContext,
    store: ImageStore,
) {
    check(people.size == USER_COUNT)
    seedCategories(db)
    val imageCache = mutableMapOf<String, String?>()
    val failedImageUrls = mutableSetOf<String>()
    val users =
        people.mapIndexed { index, person ->
            val username = person.username()
            NewUser(
                EmailAddress("$username@example.test"),
                "${person.first} ${person.last}",
                locale = "da-dk",
                lon = 10.35 + index % 6 * .015,
                lat = 55.39 + index % 5 * .012,
                id =
                    UUID.nameUUIDFromBytes(
                        "demo-user-$username".toByteArray(),
                    ),
            )
        }
    val missingUsers =
        users.filterNot { db.exists("select 1 from users where id = ?", it.id) }
    db.createUsers(missingUsers)
    val passwordHash = hashPassword(PASSWORD)
    val usernames =
        users.associateBy(
            { it.id },
            {
                it.displayName
                    .lowercase()
                    .replace("ø", "oe")
                    .replace(' ', '_')
            },
        )
    users.forEach { user ->
        db.execute(
            """
                insert into user_credentials (user_id, username, password_hash)
                values (?, ?, ?)
                on conflict (user_id) do nothing
            """.trimIndent(),
            user.id,
            usernames.getValue(user.id),
            passwordHash,
        )
    }
    val profiles = db.findUsers(users.map { it.id })
    val avatars =
        profiles.associate { profile ->
            val imageNumber = users.indexOfFirst { it.id == profile.id } + 1
            val imageUrl = "https://i.pravatar.cc/256?img=$imageNumber"
            profile.id to (
                profile.avatarUrl
                    ?: downloadCached(
                        store,
                        imageCache,
                        failedImageUrls,
                        "avatars",
                        imageUrl,
                    )
            )
        }
    db.editProfiles(
        profiles
            .filter { profile ->
                profile.bio == null ||
                    profile.avatarUrl == null
            }.map {
                ProfileEdit(
                    it.id,
                    it.version,
                    bio =
                        "Friendly local seller who values clear communication, " +
                            "fair prices and smooth handovers.",
                    avatarUrl = it.avatarUrl ?: avatars.getValue(it.id),
                )
            },
    )
    val listings =
        (0 until LISTING_COUNT).map { index ->
            val collection = collections[index % collections.size]
            val item = collection.items[index % collection.items.size]
            val seller = users[(index * 7) % users.size]
            val kind =
                when {
                    index % 29 == 0 -> ListingKind.free
                    index % 37 == 0 -> ListingKind.wanted
                    index % 41 == 0 -> ListingKind.trade
                    else -> ListingKind.sale
                }
            val price =
                if (kind == ListingKind.free) {
                    null
                } else {
                    BigDecimal(item.price + index % 5 * 25)
                }
            val title =
                if (kind == ListingKind.wanted) {
                    "Looking for ${item.name.lowercase()}"
                } else {
                    item.name
                }
            NewListing(
                seller.id,
                title,
                CategoryPath.parse(collection.category),
                10.34 + index % 13 * .008,
                55.39 + index % 11 * .006,
                "Odense",
                price,
                description =
                    "${item.description} Pickup in Odense or nearby. " +
                        "Message me if you would like more details.",
                tags = item.tags,
                imageUrls =
                    listOfNotNull(
                        downloadCached(
                            store,
                            imageCache,
                            failedImageUrls,
                            "listings",
                            listingImageUrl(
                                collection.images[
                                    index % collection.images.size,
                                ],
                            ),
                        ),
                    ),
                kind = kind,
                condition =
                    if (kind == ListingKind.wanted) {
                        null
                    } else {
                        ListingCondition.entries[
                            index %
                                ListingCondition.entries.size,
                        ]
                    },
                negotiable = kind == ListingKind.sale && index % 3 == 0,
                delivery =
                    if (index % 4 == 0) {
                        listOf(
                            DeliveryOption.pickup,
                            DeliveryOption.local_delivery,
                        )
                    } else {
                        listOf(DeliveryOption.pickup)
                    },
                postalCode = "5000",
                id =
                    UUID.nameUUIDFromBytes(
                        "demo-listing-$index".toByteArray(),
                    ),
            )
        }
    val missingListings =
        listings.filterNot {
            db.exists(
                "select 1 from listings where id = ?",
                it.id,
            )
        }
    db.createListings(missingListings)
    users.take(12).forEachIndexed { userIndex, user ->
        val userListings = listings.filter { it.sellerId != user.id }.take(8)
        userListings.forEachIndexed { listingIndex, listing ->
            if (!db.exists(
                    """
                        select 1 from listing_interactions
                        where user_id = ? and listing_id = ? and event_type = ?
                    """.trimIndent(),
                    user.id,
                    listing.id,
                    ListingInteractionType.view,
                )
            ) {
                db.recordInteraction(
                    ListingInteraction(
                        user.id,
                        ListingInteractionType.view,
                        listing.id,
                    ),
                )
            }
            if (listingIndex % 2 == userIndex % 2 &&
                !db.exists(
                    """
                        select 1 from listing_interactions
                        where user_id = ? and listing_id = ? and event_type = ?
                    """.trimIndent(),
                    user.id,
                    listing.id,
                    ListingInteractionType.impression,
                )
            ) {
                db.recordInteraction(
                    ListingInteraction(
                        user.id,
                        ListingInteractionType.impression,
                        listing.id,
                    ),
                )
            }
        }
        val collection = collections[userIndex % collections.size]
        val category1 = collection.category
        val items = collection.items
        val searchText = items.first().tags.first()
        if (!db.exists(
                """
                    select 1 from listing_interactions
                    where user_id = ?
                      and event_type = ?
                      and search_text = ?
                      and search_category = cast(? as category_path)
                """.trimIndent(),
                user.id,
                ListingInteractionType.search,
                searchText,
                category1,
            )
        ) {
            db.recordInteraction(
                ListingInteraction(
                    user.id,
                    ListingInteractionType.search,
                    text = searchText,
                    category = CategoryPath.parse(category1),
                ),
            )
        }
    }
    seedConversations(db, users, listings)
    if (failedImageUrls.isNotEmpty()) {
        System.err.println(
            "Demo data image requests failed: ${failedImageUrls.size}",
        )
    }
}

private fun seedCategories(db: DSLContext) {
    db.execute(
        """
            insert into categories (path, label)
            values
                ('sports', 'Sports'),
                ('hobbies', 'Hobbies'),
                ('baby', 'Baby'),
                ('home.kitchen', 'Kitchen'),
                ('home.garden', 'Garden'),
                ('home.tools', 'Tools'),
                ('electronics.computers', 'Computers'),
                ('electronics.audio', 'Audio'),
                ('clothing.mens', 'Mens clothing'),
                ('clothing.womens', 'Womens clothing'),
                ('books.fiction', 'Fiction'),
                ('books.nonfiction', 'Non-fiction'),
                ('vehicles.cars', 'Cars'),
                ('vehicles.motorcycles', 'Motorcycles'),
                ('vehicles.parts', 'Vehicle parts')
            on conflict do nothing
        """.trimIndent(),
    )
}

private fun DSLContext.exists(
    sql: String,
    vararg args: Any?,
): Boolean = fetchOptional(sql, *args).isPresent

private fun download(
    store: ImageStore,
    folder: String,
    url: String,
): String {
    val request =
        HttpRequest
            .newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "local-marketplace-demo-seeder")
            .GET()
            .build()
    val response =
        imageClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
    check(response.statusCode() in 200..299) {
        "Could not download demo image $url: HTTP ${response.statusCode()}"
    }
    val bytes = response.body()
    check(bytes.isNotEmpty()) { "Demo image $url was empty" }
    return store.save(
        ImageFolder.parse(folder)!!,
        ContentType.Image.JPEG,
        bytes.inputStream(),
        bytes.size.toLong(),
    )
}

private fun listingImageUrl(baseUrl: String): String =
    "$baseUrl?auto=format&fit=crop&w=1200&h=900&q=80"

private fun downloadCached(
    cacheStore: ImageStore,
    cache: MutableMap<String, String?>,
    failures: MutableSet<String>,
    folder: String,
    url: String,
): String? {
    if (cache.containsKey(url)) return cache[url]
    return try {
        download(cacheStore, folder, url).also { cache[url] = it }
    } catch (error: Exception) {
        failures += url
        cache[url] = null
        System.err.println(
            "Demo data image request failed for $url: ${error.message}",
        )
        null
    }
}

private fun seedConversations(
    db: DSLContext,
    users: List<NewUser>,
    listings: List<NewListing>,
) {
    users.take(20).forEachIndexed { index, buyer ->
        val listing =
            generateSequence(index) { it + 1 }
                .map { listings[it % listings.size] }
                .first { it.sellerId != buyer.id }
        val existing =
            db
                .fetchOptional(
                    """
                        select id
                        from conversations
                        where listing_id = ? and buyer_id = ?
                    """.trimIndent(),
                    listing.id,
                    buyer.id,
                ).orElse(null)
        if (existing == null) {
            val conversationId =
                db.startConversation(
                    listing.id,
                    buyer.id,
                    "Hi, is the ${listing.title.lowercase()} still available?",
                )
            db.sendMessage(
                conversationId,
                listing.sellerId,
                "Hi! Yes, it is still available.",
            )
            db.sendMessage(
                conversationId,
                buyer.id,
                "Great, I can collect it in Odense this week.",
            )
            db.sendMessage(
                conversationId,
                listing.sellerId,
                "That works for me. Let me know which day suits you.",
            )
            if (index % 3 == 0) {
                db.execute(
                    """
                        update conversations
                        set buyer_last_read_at = (
                            select max(created_at)
                            from messages
                            where conversation_id = ? and sender_id = ?
                        )
                        where id = ?
                    """.trimIndent(),
                    conversationId,
                    buyer.id,
>>>>>>> 2d387fb (squash)
                    conversationId,
                )
            } else {
                db.execute(
                    """
                        update conversations
                        set buyer_last_read_at = now(), seller_last_read_at = now()
                        where id = ?
                    """.trimIndent(),
                    conversationId,
                )
            }
        }
    }
}
