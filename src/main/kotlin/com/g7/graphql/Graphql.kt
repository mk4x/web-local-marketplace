@file:Suppress("TooManyFunctions")

package com.g7.graphql

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.g7.auth.AppPrincipal
import com.g7.auth.appPrincipal
import com.g7.auth.isGoogleUser
import com.g7.auth.updatePassword
import com.g7.catalog.v1.CatalogServiceGrpcKt.CatalogServiceCoroutineStub
import com.g7.catalog.v1.GetListingHistoryRequest
import com.g7.catalog.v1.GetListingsBySellerRequest
import com.g7.catalog.v1.GetListingsRequest
import com.g7.category.categories
import com.g7.chat.MessageBus
import com.g7.chat.conversation
import com.g7.chat.conversationFor
import com.g7.chat.conversationsFor
import com.g7.chat.markRead
import com.g7.chat.messagesIn
import com.g7.chat.reputationFor
import com.g7.chat.requireOpenListing
import com.g7.chat.requireOpenListingForListing
import com.g7.chat.reviewFor
import com.g7.chat.sendMessage
import com.g7.chat.startConversation
import com.g7.chat.submitReview
import com.g7.chat.unreadCount
import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.database.jooq.tables.pojos.Conversations
import com.g7.db.StaleVersionException
import com.g7.listing.Listing
import com.g7.listing.ListingBus
import com.g7.listing.ListingEdit
import com.g7.listing.ListingHit
import com.g7.listing.ListingRevision
import com.g7.listing.NewListing
import com.g7.listing.SearchFilter
import com.g7.listing.SellerListingsFilter
import com.g7.listing.listingHistory
import com.g7.listing.searchListings
import com.g7.listing.toCreateRequest
import com.g7.listing.toEditRequest
import com.g7.listing.toListing
import com.g7.listing.toListingHit
import com.g7.listing.toListingRevision
import com.g7.listing.toRecordRequest
import com.g7.listing.toSearchRequest
import com.g7.recommendation.ListingInteraction
import com.g7.recommendations.v1.RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineStub
import com.g7.recommendations.v1.RecommendedListingsRequest
import com.g7.user.ProfileEdit
import com.g7.user.UserProfile
import com.g7.user.editProfiles
import com.g7.user.findUsers
import graphql.ErrorClassification
import graphql.ErrorType
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.GraphQLError
import graphql.execution.DataFetcherExceptionHandler
import graphql.execution.DataFetcherExceptionHandlerResult
import graphql.language.SourceLocation
import graphql.schema.DataFetchingEnvironment
import graphql.schema.GraphQLSchema
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeRuntimeWiring
import graphql.schema.idl.TypeRuntimeWiring.newTypeWiring
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.reactive.asPublisher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.jooq.DSLContext
import org.jooq.EnumType
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds

private const val MAX_LIMIT = 100
private const val MESSAGE_PAGE = 50
private const val USERS = "users"
private const val LISTINGS = "listings"

private object Unauthenticated

private val log = LoggerFactory.getLogger("graphql")

internal val mapper: ObjectMapper =
    JsonMapper()
        .registerModule(
            KotlinModule
                .Builder()
                .configure(
                    KotlinFeature.NullIsSameAsDefault,
                    true,
                ).build(),
        ).configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

internal data class GraphQlRequest(
    val query: String,
    val variables: Map<String, Any?>? = null,
    val operationName: String? = null,
)

fun Application.graphQl(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus = MessageBus(),
) {
    val engine =
        GraphQL
            .newGraphQL(schema(db, catalog, recommendations, bus))
            .defaultDataFetcherExceptionHandler(errors)
            .build()
    install(WebSockets) { pingPeriod = 30.seconds }
    routing {
        graphQlSocket(engine, db, catalog)
        post("/graphql") {
            val request =
                parse(call.receiveText())
                    ?: return@post call.respond(HttpStatusCode.BadRequest)
            val result =
                withContext(Dispatchers.IO) {
                    engine.execute(
                        request.toInput(db, catalog, call.appPrincipal(db)),
                    )
                }
            call.respondText(
                mapper.writeValueAsString(result.toSpecification()),
                ContentType.Application.Json,
            )
        }
    }
}

private fun parse(body: String): GraphQlRequest? =
    runCatching {
        mapper.readValue(
            body,
            GraphQlRequest::class.java,
        )
    }.getOrNull()

internal fun GraphQlRequest.toInput(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    principal: AppPrincipal?,
): ExecutionInput =
    ExecutionInput
        .newExecutionInput()
        .query(query)
        .operationName(operationName)
        .variables(variables.orEmpty())
        .dataLoaderRegistry(loaders(db, catalog))
        .graphQLContext(
            principal?.let { mapOf("principal" to it) } ?: emptyMap(),
        ).build()

private fun loaders(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
): DataLoaderRegistry {
    val users =
        DataLoaderFactory.newMappedDataLoader<UUID, UserProfile> {
            val found =
                db.findUsers(it.toList()).associateBy { user ->
                    user.id
                }
            CompletableFuture.completedFuture(found)
        }
    val listings =
        DataLoaderFactory.newMappedDataLoader<UUID, Listing> {
            val request =
                GetListingsRequest
                    .newBuilder()
                    .addAllIds(it.map { id -> id.toString() })
                    .build()
            val response = runBlocking { catalog.getListings(request) }
            val found =
                response.listingsList
                    .map { l ->
                        l.toListing()
                    }.associateBy { l -> l.id }
            CompletableFuture.completedFuture(found)
        }

    return DataLoaderRegistry
        .newRegistry()
        .register(USERS, users)
        .register(LISTINGS, listings)
        .build()
}

private fun schema(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus,
): GraphQLSchema {
    val sdl =
        checkNotNull(
            GraphQlRequest::class.java.getResource("/schema.graphqls"),
        ).readText()
    return SchemaGenerator().makeExecutableSchema(
        SchemaParser().parse(sdl),
        wiring(db, catalog, recommendations, bus),
    )
}

private fun wiring(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus,
): RuntimeWiring =
    RuntimeWiring
        .newRuntimeWiring()
        .type(byLiteral<ListingKind>())
        .type(byLiteral<ListingStatus>())
        .type(byLiteral<ListingCondition>())
        .type("Query") { queries(db, catalog, recommendations, it) }
        .type("Mutation") { mutations(db, catalog, recommendations, bus, it) }
        .type("Listing") { nestedSeller(it) }
        .type("User") { nestedUser(it) }
        .type("Conversation") { nestedConversation(db, it) }
        .type("ListingHit") { nestedListing(it) }
        .type("Subscription") { subscriptions(db, recommendations, bus, it) }
        .build()

private inline fun <reified E> byLiteral(): TypeRuntimeWiring.Builder
        where E : Enum<E>, E : EnumType =
    newTypeWiring(E::class.java.simpleName).enumValues { literal ->
        enumValues<E>().first { it.literal == literal }
    }

private fun queries(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("user") { env ->
            val id = env.id()
            env.user(id)
        }.dataFetcher("listing") { env -> env.listing(env.id()) }
        .dataFetcher("searchListings") { env ->
            val filter = env.input(SearchFilter::class.java, "filter")
            val capped = filter.capped()
            if (env.getArgument<Boolean>("personalized") == true) {
                recommendedListings(
                    recommendations,
                    env.principal().userId,
                    capped,
                )
            } else {
                val response =
                    runBlocking {
                        catalog.searchListings(
                            capped.toSearchRequest(),
                        )
                    }
                response.hitsList.map { it.toListingHit() }
            }
        }.dataFetcher("listingHistory") { env ->
            listingHistory(catalog, env.id(), env.principal().userId)
        }.dataFetcher("categories") { db.categories() }
        .dataFetcher("recommendedListings") { env ->
            val filter = env.input(SearchFilter::class.java, "filter").capped()
            recommendedListings(recommendations, env.principal().userId, filter)
        }.dataFetcher(
            "conversations",
        ) { env -> db.conversationsFor(env.principal().userId) }
        .dataFetcher("conversation") { env ->
            db.conversationFor(env.id(), env.principal().userId)
        }.dataFetcher("reputation") { env ->
            db.reputationFor(env.uuid("userId"))
        }.dataFetcher("myListings") { env ->
            val filter =
                SellerListingsFilter(
                    sellerId = env.principal().userId,
                    limit = env.getArgument<Int>("limit") ?: 30,
                    offset = env.getArgument<Int>("offset") ?: 0,
                )
            val request =
                GetListingsBySellerRequest
                    .newBuilder()
                    .setSellerId(filter.sellerId.toString())
                    .setLimit(filter.limit)
                    .setOffset(filter.offset)
                    .build()
            val response = runBlocking { catalog.getListingsBySeller(request) }
            response.listingsList.map { it.toListing() }
        }

@Suppress("LongMethod")
private fun mutations(
    db: DSLContext,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("editProfile") { env ->
            val principal = env.principal()
            val input = env.input(ProfileEdit::class.java)
            require(input.userId == principal.userId) { "Forbidden" }
            if (db.isGoogleUser(principal.userId)) {
                require(input.email == null) {
                    "Google accounts cannot change their email address"
                }
                require(input.password == null) {
                    "Google accounts cannot change their password"
                }
            }
            input.password?.let { db.updatePassword(principal.userId, it) }
            db.editProfile(input)
        }.dataFetcher("createListing") { env ->
            val principal = env.principal()
            val input = env.input(NewListing::class.java)
            require(input.sellerId == principal.userId) { "Forbidden" }
            val created =
                runBlocking { catalog.createListing(input.toCreateRequest()) }
            created.toListing().also { ListingBus.listings.tryEmit(it) }
        }.dataFetcher("editListing") { env ->
            val principal = env.principal()
            val input = env.input(ListingEdit::class.java)
            require(input.sellerId == principal.userId) { "Forbidden" }
            val edited =
                runBlocking { catalog.editListing(input.toEditRequest()) }
            edited.toListing()
        }.dataFetcher("startConversation") { env ->
            val listingId = env.uuid("listingId")
            db.requireOpenListingForListing(listingId)
            val id =
                db.startConversation(
                    listingId,
                    env.principal().userId,
                    env.string("body"),
                )
            bus.publish(db.messagesIn(id, 1).last())
            db.conversation(id)
        }.dataFetcher("sendMessage") { env ->
            val userId = env.principal().userId
            val conv = db.conversationFor(env.uuid("conversationId"), userId)
            requireNotNull(conv) { "Forbidden" }
            db.requireOpenListing(conv.id)
            db
                .sendMessage(conv.id, userId, env.string("body"))
                .also { bus.publish(it) }
        }.dataFetcher("markRead") { env ->
            val userId = env.principal().userId
            val conv = db.conversationFor(env.uuid("conversationId"), userId)
            requireNotNull(conv) { "Forbidden" }
            db.markRead(conv, userId).also { bus.publishRead(it) }
        }.dataFetcher("submitReview") { env ->
            db.submitReview(
                env.uuid("conversationId"),
                env.principal().userId,
                env.getArgument("thumbsUp")!!,
            )
        }.dataFetcher("recordListingInteraction") { env ->
            recordInteraction(
                recommendations,
                env
                    .input(ListingInteraction::class.java)
                    .copy(userId = env.principal().userId),
            )
            true
        }

private fun subscriptions(
    db: DSLContext,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("messageAdded") { env ->
            val userId = env.principal().userId
            bus.messages
                .filter { msg ->
                    val c = db.conversation(msg.conversationId)
                    c != null && (c.buyerId == userId || c.sellerId == userId)
                }.asPublisher()
        }.dataFetcher("conversationRead") { env ->
            // only convs the user is in
            val userId = env.principal().userId
            bus.reads
                .filter { c -> c.buyerId == userId || c.sellerId == userId }
                .asPublisher()
        }.dataFetcher("listingAdded") { ListingBus.listings.asPublisher() }
        .dataFetcher("recommendedListings") { env ->
            val userId = env.principal().userId
            val filter = env.input(SearchFilter::class.java, "filter").capped()
            ListingBus.listings
                .map { recommendedListings(recommendations, userId, filter) }
                .asPublisher()
        }

private fun DataFetchingEnvironment.principal(): AppPrincipal =
    when (
        val principal =
            graphQlContext.getOrDefault<Any>("principal", Unauthenticated)
    ) {
        is AppPrincipal -> principal
        else -> error("Unauthenticated")
    }

private fun nestedSeller(
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type.dataFetcher("seller") { env ->
        val listing = checkNotNull(env.getSource<Listing>())
        env.user(listing.sellerId)
    }

private fun nestedUser(
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type.dataFetcher("email") { env ->
        checkNotNull(env.getSource<UserProfile>()).email.address
    }

private fun nestedConversation(
    db: DSLContext,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("listing") { env -> env.listing(env.source().listingId) }
        .dataFetcher("buyer") { env -> env.user(env.source().buyerId) }
        .dataFetcher("seller") { env -> env.user(env.source().sellerId) }
        .dataFetcher("messages") { env ->
            val limit = env.getArgument<Int>("limit") ?: MESSAGE_PAGE
            db.messagesIn(
                env.source().id,
                limit.coerceIn(1, MAX_LIMIT),
                env.getArgument<String>("before")?.let(UUID::fromString),
            )
        }.dataFetcher(
            "lastMessage",
        ) { env -> db.messagesIn(env.source().id, 1).lastOrNull() }
        .dataFetcher("otherLastReadAt") { env ->
            // if the user is the buyer, the other one is the seller, and the other way
            val conv = env.source()
            if (conv.buyerId == env.principal().userId) {
                conv.sellerLastReadAt?.toString()
            } else {
                conv.buyerLastReadAt?.toString()
            }
        }.dataFetcher("unreadCount") { env ->
            db.unreadCount(env.source(), env.principal().userId)
        }.dataFetcher("myReview") { env ->
            db.reviewFor(env.source().id, env.principal().userId)
        }

private fun nestedListing(
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type.dataFetcher("listing") { env ->
        val hit = checkNotNull(env.getSource<ListingHit>())
        env.listing(hit.id)
    }

private fun DataFetchingEnvironment.user(
    id: UUID,
): CompletableFuture<UserProfile> =
    checkNotNull(getDataLoader<UUID, UserProfile>(USERS)).load(id)

private fun DataFetchingEnvironment.listing(
    id: UUID,
): CompletableFuture<Listing> =
    checkNotNull(getDataLoader<UUID, Listing>(LISTINGS)).load(id)

private fun DataFetchingEnvironment.id(): UUID =
    UUID.fromString(checkNotNull(getArgument<String>("id")))

private fun DataFetchingEnvironment.uuid(name: String): UUID =
    UUID.fromString(checkNotNull(getArgument<String>(name)))

private fun DataFetchingEnvironment.string(name: String): String =
    checkNotNull(getArgument<String>(name))

private fun DataFetchingEnvironment.source(): Conversations =
    checkNotNull(getSource())

private fun <T> DataFetchingEnvironment.input(
    type: Class<T>,
    name: String = "input",
): T = mapper.convertValue(getArgument<Any>(name), type)

private fun SearchFilter.capped() =
    copy(
        limit = limit.coerceIn(1, MAX_LIMIT),
        offset = offset.coerceAtLeast(0),
    )

private fun SellerListingsFilter.capped() =
    copy(
        limit = limit.coerceIn(1, MAX_LIMIT),
        offset = offset.coerceAtLeast(0),
    )

private fun DSLContext.editProfile(edit: ProfileEdit): UserProfile {
    editProfiles(listOf(edit))
    return findUsers(listOf(edit.userId)).single()
}

private class ClientError(
    private val text: String,
    private val where: List<Any>,
) : GraphQLError {
    override fun getMessage(): String = text

    override fun getLocations(): List<SourceLocation>? = null

    override fun getErrorType(): ErrorClassification =
        ErrorType.DataFetchingException

    override fun getPath(): List<Any> = where
}

private val errors =
    DataFetcherExceptionHandler { params ->
        val cause = params.exception
        val text =
            (cause as? StaleVersionException)?.message
                ?: "Internal error".also { log.error("Fetch failed", cause) }

        val error = ClientError(text, params.path.toList())

        CompletableFuture.completedFuture(
            DataFetcherExceptionHandlerResult.newResult(error).build(),
        )
    }

private fun listingHistory(
    catalog: CatalogServiceCoroutineStub,
    listingId: UUID,
    userId: UUID,
): List<ListingRevision> {
    val found =
        runBlocking {
            catalog.getListings(
                GetListingsRequest
                    .newBuilder()
                    .addIds(
                        listingId.toString(),
                    ).build(),
            )
        }
    val listing = found.listingsList.singleOrNull()
    require(listing?.sellerId == userId.toString()) { "Forbidden" }
    val history =
        runBlocking {
            catalog.getListingHistory(
                GetListingHistoryRequest
                    .newBuilder()
                    .setListingId(
                        listingId.toString(),
                    ).build(),
            )
        }
    return history.revisionsList.map { it.toListingRevision() }
}

private fun recommendedListings(
    recommendations: RecommendationsServiceCoroutineStub,
    userId: UUID,
    filter: SearchFilter,
): List<ListingHit> {
    val request =
        RecommendedListingsRequest
            .newBuilder()
            .setUserId(userId.toString())
            .setFilter(filter.toSearchRequest())
            .build()
    val response = runBlocking { recommendations.recommendedListings(request) }
    return response.hitsList.map { it.toListingHit() }
}

private fun recordInteraction(
    recommendations: RecommendationsServiceCoroutineStub,
    interaction: ListingInteraction,
) {
    runBlocking {
        recommendations.recordInteraction(
            interaction.toRecordRequest(),
        )
    }
}
