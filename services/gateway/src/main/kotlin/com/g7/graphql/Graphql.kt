@file:Suppress("TooManyFunctions")

package com.g7.graphql

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.g7.accounts.v1.AccountsServiceGrpcKt.AccountsServiceCoroutineStub
import com.g7.accounts.v1.GetUsersRequest
import com.g7.accounts.v1.UpdateProfileRequest
import com.g7.accounts.v1.UserProfile
import com.g7.auth.AppPrincipal
import com.g7.auth.appPrincipal
import com.g7.catalog.v1.CatalogServiceGrpcKt.CatalogServiceCoroutineStub
import com.g7.catalog.v1.GetListingHistoryRequest
import com.g7.catalog.v1.GetListingsBySellerRequest
import com.g7.catalog.v1.GetListingsRequest
import com.g7.database.jooq.enums.ListingCondition
import com.g7.database.jooq.enums.ListingKind
import com.g7.database.jooq.enums.ListingStatus
import com.g7.listing.Listing
import com.g7.listing.ListingBus
import com.g7.listing.ListingEdit
import com.g7.listing.ListingHit
import com.g7.listing.ListingRevision
import com.g7.listing.NewListing
import com.g7.listing.SearchFilter
import com.g7.listing.toCreateRequest
import com.g7.listing.toEditRequest
import com.g7.listing.toListing
import com.g7.listing.toListingHit
import com.g7.listing.toListingRevision
import com.g7.listing.toRecordRequest
import com.g7.listing.toSearchRequest
import com.g7.messaging.v1.Conversation
import com.g7.messaging.v1.GetConversationRequest
import com.g7.messaging.v1.GetConversationsRequest
import com.g7.messaging.v1.GetMessagesRequest
import com.g7.messaging.v1.GetReputationRequest
import com.g7.messaging.v1.MarkReadRequest
import com.g7.messaging.v1.Message
import com.g7.messaging.v1.MessagingServiceGrpcKt.MessagingServiceCoroutineStub
import com.g7.messaging.v1.Review
import com.g7.messaging.v1.SendMessageRequest
import com.g7.messaging.v1.StartConversationRequest
import com.g7.messaging.v1.SubmitReviewRequest
import com.g7.recommendation.ListingInteraction
import com.g7.recommendations.v1.RecommendationsServiceGrpcKt.RecommendationsServiceCoroutineStub
import com.g7.recommendations.v1.RecommendedListingsRequest
import com.g7.user.ProfileEdit
import com.google.protobuf.Empty
import com.google.protobuf.Timestamp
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
import io.grpc.Status
import io.grpc.StatusException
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
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.reactive.asPublisher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.jooq.EnumType
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration.Companion.seconds

private const val DEFAULT_LISTING_PAGE = 30
private const val MAX_LIMIT = 100
private const val MESSAGE_PAGE = 50
private const val USERS = "users"
private const val LISTINGS = "listings"

private object Unauthenticated

private const val PERCENT = 100.0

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
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    messaging: MessagingServiceCoroutineStub,
) {
    val bus = MessageBus()
    val engine =
        GraphQL
            .newGraphQL(
                schema(accounts, catalog, recommendations, messaging, bus),
            ).defaultDataFetcherExceptionHandler(errors)
            .build()
    install(WebSockets) { pingPeriod = 30.seconds }
    routing {
        graphQlSocket(engine, accounts, catalog)
        post("/graphql") {
            val request =
                parse(call.receiveText())
                    ?: return@post call.respond(HttpStatusCode.BadRequest)
            val result =
                withContext(Dispatchers.IO) {
                    engine.execute(
                        request.toInput(
                            accounts,
                            catalog,
                            call.appPrincipal(accounts),
                        ),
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
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    principal: AppPrincipal?,
): ExecutionInput =
    ExecutionInput
        .newExecutionInput()
        .query(query)
        .operationName(operationName)
        .variables(variables.orEmpty())
        .dataLoaderRegistry(loaders(accounts, catalog))
        .graphQLContext(
            principal?.let { mapOf("principal" to it) } ?: emptyMap(),
        ).build()

private fun loaders(
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
): DataLoaderRegistry {
    val users =
        DataLoaderFactory.newMappedDataLoader<UUID, UserProfile> {
            val request =
                GetUsersRequest
                    .newBuilder()
                    .addAllUserIds(
                        it.map(UUID::toString),
                    ).build()
            val found =
                runBlocking {
                    accounts.getUsers(
                        request,
                    )
                }.usersList.associateBy { user ->
                    UUID.fromString(user.id)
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
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    messaging: MessagingServiceCoroutineStub,
    bus: MessageBus,
): GraphQLSchema {
    val sdl =
        checkNotNull(
            GraphQlRequest::class.java.getResource("/schema.graphqls"),
        ).readText()
    return SchemaGenerator().makeExecutableSchema(
        SchemaParser().parse(sdl),
        wiring(accounts, catalog, recommendations, messaging, bus),
    )
}

private fun wiring(
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    messaging: MessagingServiceCoroutineStub,
    bus: MessageBus,
): RuntimeWiring =
    RuntimeWiring
        .newRuntimeWiring()
        .type(byLiteral<ListingKind>())
        .type(byLiteral<ListingStatus>())
        .type(byLiteral<ListingCondition>())
        .type("Query") {
            messagingQueries(messaging, queries(catalog, recommendations, it))
        }.type("Mutation") {
            messagingMutations(
                messaging,
                bus,
                mutations(accounts, catalog, recommendations, it),
            )
        }.type("Listing") { nestedSeller(it) }
        .type("User") { nestedUser(nestedPublicProfile(it)) }
        .type("Seller") { nestedPublicProfile(it) }
        .type("Conversation") { nestedConversation(messaging, it) }
        .type("Message") { type ->
            type.dataFetcher("createdAt") {
                it.getSource<Message>()!!.createdAt.isoString()
            }
        }.type("Review") { type ->
            type.dataFetcher(
                "createdAt",
            ) { it.getSource<Review>()!!.createdAt.isoString() }
        }.type("ListingHit") { nestedListing(it) }
        .type(
            "Subscription",
        ) { subscriptions(messaging, recommendations, bus, it) }
        .build()

private inline fun <reified E> byLiteral(): TypeRuntimeWiring.Builder
        where E : Enum<E>, E : EnumType =
    newTypeWiring(E::class.java.simpleName).enumValues { literal ->
        enumValues<E>().first { it.literal == literal }
    }

private fun queries(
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
        }.dataFetcher("categories") {
            runBlocking {
                catalog.getCategories(Empty.getDefaultInstance())
            }.categoriesList
        }.dataFetcher("recommendedListings") { env ->
            val filter = env.input(SearchFilter::class.java, "filter").capped()
            recommendedListings(recommendations, env.principal().userId, filter)
        }.dataFetcher("myListings") { env ->
            val limit = env.getArgument<Int>("limit") ?: DEFAULT_LISTING_PAGE
            val offset = env.getArgument<Int>("offset") ?: 0
            val request =
                GetListingsBySellerRequest
                    .newBuilder()
                    .setSellerId(env.principal().userId.toString())
                    .setLimit(limit)
                    .setOffset(offset)
                    .build()
            val response = runBlocking { catalog.getListingsBySeller(request) }
            response.listingsList.map { it.toListing() }
        }

@Suppress("LongMethod")
private fun mutations(
    accounts: AccountsServiceCoroutineStub,
    catalog: CatalogServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("editProfile") { env ->
            val principal = env.principal()
            val input = env.input(ProfileEdit::class.java)
            require(input.userId == principal.userId) { "Forbidden" }
            val request =
                UpdateProfileRequest
                    .newBuilder()
                    .setSessionToken(principal.token)
                    .setExpectedVersion(input.expectedVersion)
                    .setRemoveAvatar(input.removeAvatar)
                    .setClearLocation(input.clearLocation)
                    .apply {
                        input.displayName?.let(::setDisplayName)
                        input.phone?.let(::setPhone)
                        input.bio?.let(::setBio)
                        input.avatarUrl?.let(::setAvatarUrl)
                        input.email?.let(::setEmail)
                        input.password?.let(::setPassword)
                        input.locale?.let(::setLocale)
                        input.lon?.let(::setLongitude)
                        input.lat?.let(::setLatitude)
                    }.build()
            runBlocking { accounts.updateProfile(request) }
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
        }.dataFetcher("recordListingInteraction") { env ->
            recordInteraction(
                recommendations,
                env
                    .input(ListingInteraction::class.java)
                    .copy(userId = env.principal().userId),
            )
            true
        }

private fun messagingQueries(
    messaging: MessagingServiceCoroutineStub,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("conversations") { env ->
            val request =
                GetConversationsRequest
                    .newBuilder()
                    .setUserId(
                        env.principal().userId.toString(),
                    ).build()
            runBlocking {
                messaging.getConversations(
                    request,
                )
            }.conversationsList
        }.dataFetcher("conversation") { env ->
            runBlocking {
                messaging.conversationFor(
                    env.id().toString(),
                    env.principal().userId,
                )
            }
        }.dataFetcher("reputation") { env ->
            val request =
                GetReputationRequest
                    .newBuilder()
                    .setUserId(
                        env.uuid("userId").toString(),
                    ).build()
            val score = runBlocking { messaging.getReputation(request) }
            val total = score.up + score.down
            mapOf(
                "up" to score.up,
                "down" to score.down,
                "total" to total,
                "percent" to
                    if (total ==
                        0
                    ) {
                        null
                    } else {
                        Math.round(PERCENT * score.up / total).toInt()
                    },
            )
        }

@Suppress("LongMethod")
private fun messagingMutations(
    messaging: MessagingServiceCoroutineStub,
    bus: MessageBus,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("startConversation") { env ->
            val request =
                StartConversationRequest
                    .newBuilder()
                    .setListingId(env.uuid("listingId").toString())
                    .setBuyerId(env.principal().userId.toString())
                    .setBody(env.string("body"))
                    .build()
            runBlocking { messaging.startConversation(request) }.also {
                bus.publish(it, it.lastMessage)
            }
        }.dataFetcher("sendMessage") { env ->
            val userId = env.principal().userId
            val id = env.uuid("conversationId").toString()
            runBlocking {
                val conversation =
                    requireNotNull(
                        messaging.conversationFor(id, userId),
                    ) { "Forbidden" }
                val request =
                    SendMessageRequest
                        .newBuilder()
                        .setConversationId(id)
                        .setSenderId(
                            userId.toString(),
                        ).setBody(env.string("body"))
                        .build()
                messaging
                    .sendMessage(
                        request,
                    ).also { bus.publish(conversation, it) }
            }
        }.dataFetcher("markRead") { env ->
            val request =
                MarkReadRequest
                    .newBuilder()
                    .setConversationId(
                        env.uuid("conversationId").toString(),
                    ).setUserId(env.principal().userId.toString())
                    .build()
            runBlocking {
                messaging.markRead(
                    request,
                )
            }.also { bus.publishRead(it) }
        }.dataFetcher("submitReview") { env ->
            val request =
                SubmitReviewRequest
                    .newBuilder()
                    .setConversationId(
                        env.uuid("conversationId").toString(),
                    ).setUserId(
                        env.principal().userId.toString(),
                    ).setThumbsUp(env.getArgument<Boolean>("thumbsUp")!!)
                    .build()
            runBlocking { messaging.submitReview(request) }
        }

private fun subscriptions(
    messaging: MessagingServiceCoroutineStub,
    recommendations: RecommendationsServiceCoroutineStub,
    bus: MessageBus,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("messageAdded") { env ->
            val userId = env.principal().userId
            bus.messages
                .filter { (conversation, _) ->
                    conversation.includes(userId)
                }.map { (_, message) -> message }
                .asPublisher()
        }.dataFetcher("conversationRead") { env ->
            val userId = env.principal().userId
            bus.reads
                .filter { it.includes(userId) }
                .mapNotNull {
                    messaging.conversationFor(
                        it.id,
                        userId,
                    )
                }.asPublisher()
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
    type
        .dataFetcher("phone") {
            it.getSource<UserProfile>()?.let { user ->
                user.phone.takeIf { user.hasPhone() }
            }
        }.dataFetcher("lon") {
            it.getSource<UserProfile>()?.let { user ->
                user.longitude.takeIf { user.hasLongitude() }
            }
        }.dataFetcher("lat") {
            it.getSource<UserProfile>()?.let { user ->
                user.latitude.takeIf { user.hasLatitude() }
            }
        }

private fun nestedPublicProfile(
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher("bio") {
            it.getSource<UserProfile>()?.let { user ->
                user.bio.takeIf { user.hasBio() }
            }
        }.dataFetcher("avatarUrl") {
            it.getSource<UserProfile>()?.let { user ->
                user.avatarUrl.takeIf { user.hasAvatarUrl() }
            }
        }

private fun nestedConversation(
    messaging: MessagingServiceCoroutineStub,
    type: TypeRuntimeWiring.Builder,
): TypeRuntimeWiring.Builder =
    type
        .dataFetcher(
            "listing",
        ) { env -> env.listing(UUID.fromString(env.source().listingId)) }
        .dataFetcher(
            "buyer",
        ) { env -> env.user(UUID.fromString(env.source().buyerId)) }
        .dataFetcher(
            "seller",
        ) { env -> env.user(UUID.fromString(env.source().sellerId)) }
        .dataFetcher("messages") { env ->
            val limit =
                (
                    env.getArgument<Int>(
                        "limit",
                    ) ?: MESSAGE_PAGE
                ).coerceIn(1, MAX_LIMIT)
            val request =
                GetMessagesRequest
                    .newBuilder()
                    .setUserId(
                        env.principal().userId.toString(),
                    ).setConversationId(env.source().id)
                    .setLimit(limit)
                    .apply {
                        env
                            .getArgument<String>(
                                "before",
                            )?.let(::setBeforeMessageId)
                    }.build()
            runBlocking { messaging.getMessages(request) }.messagesList
        }.dataFetcher("lastMessage") { env ->
            env.source().let {
                it.lastMessage.takeIf { _ ->
                    it.hasLastMessage()
                }
            }
        }.dataFetcher("otherLastReadAt") { env ->
            env.source().let {
                it.otherLastReadAt
                    .takeIf { _ ->
                        it.hasOtherLastReadAt()
                    }?.isoString()
            }
        }.dataFetcher("myReview") { env ->
            env.source().let { it.myReview.takeIf { _ -> it.hasMyReview() } }
        }

private fun Timestamp.isoString(): String =
    Instant.ofEpochSecond(seconds, nanos.toLong()).toString()

private fun Conversation.includes(userId: UUID): Boolean =
    userId.toString() == buyerId || userId.toString() == sellerId

private suspend fun MessagingServiceCoroutineStub.conversationFor(
    id: String,
    userId: UUID,
): Conversation? =
    try {
        getConversation(
            GetConversationRequest
                .newBuilder()
                .setConversationId(
                    id,
                ).setUserId(userId.toString())
                .build(),
        )
    } catch (error: StatusException) {
        if (error.status.code in
            setOf(Status.Code.PERMISSION_DENIED, Status.Code.NOT_FOUND)
        ) {
            null
        } else {
            throw error
        }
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

private fun DataFetchingEnvironment.source(): Conversation =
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
            (cause as? StatusException)
                ?.status
                ?.takeIf {
                    it.code == Status.Code.ABORTED &&
                        params.fieldDefinition.name == "editProfile"
                }?.description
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
