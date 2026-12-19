// Copyright 2026 Petroniq, Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.opengroup.osdu.storage.swagger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Yaml31;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.opengroup.osdu.core.common.http.CollaborationContextFactory;
import org.opengroup.osdu.core.common.info.VersionInfoBuilder;
import org.opengroup.osdu.core.common.logging.JaxRsDpsLog;
import org.opengroup.osdu.core.common.model.entitlements.Acl;
import org.opengroup.osdu.core.common.model.http.DpsHeaders;
import org.opengroup.osdu.core.common.model.indexer.OperationType;
import org.opengroup.osdu.core.common.model.legal.Legal;
import org.opengroup.osdu.core.common.model.storage.RecordMetadata;
import org.opengroup.osdu.core.common.model.storage.RecordState;
import org.opengroup.osdu.core.common.model.tenant.TenantInfo;
import org.opengroup.osdu.storage.api.CopyRecordReferencesApi;
import org.opengroup.osdu.storage.api.HealthCheckApi;
import org.opengroup.osdu.storage.api.InfoApi;
import org.opengroup.osdu.storage.api.PatchApi;
import org.opengroup.osdu.storage.api.QueryApi;
import org.opengroup.osdu.storage.api.RecordApi;
import org.opengroup.osdu.storage.api.ReplayApi;
import org.opengroup.osdu.storage.di.BeanConfig;
import org.opengroup.osdu.storage.di.SchemaEndpointsConfig;
import org.opengroup.osdu.storage.logging.StorageAuditLogger;
import org.opengroup.osdu.storage.mapper.CreateUpdateRecordsResponseMapper;
import org.opengroup.osdu.storage.provider.interfaces.ICloudStorage;
import org.opengroup.osdu.storage.provider.interfaces.IMessageBus;
import org.opengroup.osdu.storage.provider.interfaces.IRecordsMetadataRepository;
import org.opengroup.osdu.storage.service.BatchService;
import org.opengroup.osdu.storage.service.BulkUpdateRecordService;
import org.opengroup.osdu.storage.service.CopyRecordReferencesService;
import org.opengroup.osdu.storage.service.DataAuthorizationService;
import org.opengroup.osdu.storage.service.IngestionService;
import org.opengroup.osdu.storage.service.PatchRecordsService;
import org.opengroup.osdu.storage.service.PersistenceService;
import org.opengroup.osdu.storage.service.QueryServiceImpl;
import org.opengroup.osdu.storage.service.RecordServiceImpl;
import org.opengroup.osdu.storage.service.replay.ReplayService;
import org.opengroup.osdu.storage.util.EncodeDecode;
import org.opengroup.osdu.storage.util.GlobalExceptionMapper;
import org.opengroup.osdu.storage.util.api.RecordUtil;
import org.opengroup.osdu.storage.validation.api.JsonMergePatchValidator;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.PropertySource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    classes = StorageOpenApiTest.OpenApiTestConfiguration.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"server.address=127.0.0.1", "server.servlet.context-path=/api/storage/v2",
            "feature.replay.enabled=true"})
@ActiveProfiles("storage-openapi-test")
class StorageOpenApiTest {
    private static final String BASE_PATH = "/api/storage/v2";
    private static final String RECORD_ID = "opendes:doc:openapi-test";
    private static final String JSON = "application/json";

    @LocalServerPort private int port;
    @MockitoBean private IRecordsMetadataRepository repository;
    @MockitoBean private ICloudStorage cloudStorage;
    @MockitoBean private TenantInfo tenant;
    @MockitoBean private DataAuthorizationService dataAuthorization;
    @MockitoBean private StorageAuditLogger auditLogger;
    @MockitoBean private JaxRsDpsLog logger;
    @MockitoBean private DpsHeaders headers;
    @MockitoBean private IngestionService ingestionService;
    @MockitoBean private IMessageBus messageBus;
    @MockitoBean private RecordUtil recordUtil;
    @MockitoBean private JsonMergePatchValidator mergePatchValidator;
    @MockitoBean private PersistenceService persistenceService;
    @MockitoBean private CollaborationContextFactory collaborationContextFactory;
    @MockitoBean private CreateUpdateRecordsResponseMapper createUpdateRecordsResponseMapper;
    @MockitoBean private BulkUpdateRecordService bulkUpdateRecordService;
    @MockitoBean private PatchRecordsService patchRecordsService;
    @MockitoBean private CopyRecordReferencesService copyRecordReferencesService;
    @MockitoBean private ReplayService replayService;
    @MockitoBean private BatchService batchService;
    @MockitoBean private VersionInfoBuilder versionInfoBuilder;

    @Test
    void generatedSpecDeclaresRecordsOnceAndDocumentsRecordObjects() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            JsonNode config = Json.mapper().readTree(send(client, "/api-docs/swagger-config", "GET", null));
            assertThat(config.path("url").asText()).isEqualTo(BASE_PATH + "/api-docs");
            String yaml = send(client, "/api-docs.yaml", "GET", null);
            String capturePath = System.getProperty("storage.openapi.capture");
            if (capturePath != null) {
                Files.writeString(Path.of(capturePath), yaml);
            }
            JsonNode spec = Yaml31.mapper().readTree(yaml);
            var recordDescriptions = spec.path("tags").valueStream()
                    .filter(tag -> "records".equals(tag.path("name").asText()))
                    .map(tag -> tag.path("description").asText()).toList();
            JsonNode paths = spec.path("paths");
            assertAll(
                    () -> assertThat(recordDescriptions).containsExactly("Records management operations"),
                    () -> assertThat(paths.path("/records/copy").path("put").path("tags")
                            .valueStream().map(JsonNode::asText).toList()).containsExactly("records"),
                    () -> assertThat(responseSchema(paths, "/records/{id}", "get").path("type").asText())
                            .isEqualTo("object"),
                    () -> assertThat(responseSchema(paths, "/records/{id}/{version}", "get").path("type").asText())
                            .isEqualTo("object"),
                    () -> assertThat(responseSchema(paths, "/records/{id}", "patch").path("type").asText())
                            .isEqualTo("object"),
                    () -> assertThat(responseSchema(paths, "/records", "get").path("$ref").asText())
                            .isEqualTo("#/components/schemas/RecordInfoQueryResult"),
                    () -> assertThat(paths.path("/records").path("patch").path("parameters").valueStream()
                            .filter(parameter -> "data-partition-id".equals(parameter.path("name").asText()))
                            .count()).isEqualTo(1));
        }
    }

    @Test
    void recordEndpointsReturnJsonObjectsIncludingAnEmptyProjection() throws Exception {
        RecordMetadata metadata = new RecordMetadata();
        metadata.setId(RECORD_ID);
        metadata.setKind("opendes:wks:doc:1.0.0");
        metadata.setStatus(RecordState.active);
        metadata.setGcsVersionPaths(List.of(RECORD_ID + "/1", RECORD_ID + "/2"));
        metadata.setAcl(new Acl(new String[]{"data.fixture.viewers@opendes.example.com"},
                new String[]{"data.fixture.owners@opendes.example.com"}));
        Legal legal = new Legal();
        legal.setLegaltags(Set.of("opendes-fixture"));
        legal.setOtherRelevantDataCountries(Set.of("US"));
        metadata.setLegal(legal);
        when(tenant.getName()).thenReturn("opendes");
        when(headers.getUserEmail()).thenReturn("tester@example.com");
        when(repository.get(RECORD_ID, Optional.empty())).thenReturn(metadata);
        when(cloudStorage.read(metadata, 1L, true)).thenReturn("""
                {"data":{"name":"Historical name"}}
                """);
        when(cloudStorage.read(metadata, 2L, true)).thenReturn("""
                {"data":{"name":"Current name","depth":1000}}
                """);
        when(dataAuthorization.validateViewerOrOwnerAccess(metadata, OperationType.view)).thenReturn(true);
        when(dataAuthorization.validateOwnerAccess(metadata, OperationType.update)).thenReturn(true);

        try (HttpClient client = HttpClient.newHttpClient()) {
            String recordPath = "/records/" + RECORD_ID;
            assertRecord(send(client, recordPath, "GET", null), 2L, "Current name");
            assertRecord(send(client, recordPath + "/1", "GET", null), 1L, "Historical name");
            JsonNode projection = Json.mapper().readTree(
                    send(client, recordPath + "?attribute=data.missing", "GET", null));
            assertThat(projection.path("data").isObject()).isTrue();
            assertThat(projection.path("data").size()).isZero();
            assertRecord(send(client, recordPath, "PATCH", """
                    {"data":{"name":"Updated name"}}
                    """), 2L, "Updated name");
            assertRecord(send(client, recordPath, "PATCH", """
                    {"deleted":true}
                    """), 2L, "Current name");
        }
    }

    private static JsonNode responseSchema(JsonNode paths, String path, String method) {
        return paths.path(path).path(method).path("responses").path("200")
                .path("content").path(JSON).path("schema");
    }

    private static void assertRecord(String body, long version, String name) throws Exception {
        JsonNode record = Json.mapper().readTree(body);
        assertThat(record.isObject()).isTrue();
        assertThat(record.path("id").asText()).isEqualTo(RECORD_ID);
        assertThat(record.path("version").asLong()).isEqualTo(version);
        assertThat(record.path("data").path("name").asText()).isEqualTo(name);
    }

    private String send(HttpClient client, String path, String method, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + BASE_PATH + path));
        if (body == null) {
            request.GET();
        } else {
            request.header("Content-Type", "application/merge-patch+json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(200);
        if (path.startsWith("/records")) {
            assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                    contentType -> assertThat(contentType).startsWith(JSON));
        }
        return response.body();
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("storage-openapi-test")
    @EnableAutoConfiguration(exclude = UserDetailsServiceAutoConfiguration.class)
    @PropertySource("classpath:swagger.properties")
    @Import({SwaggerConfiguration.class, SwaggerConfigurationProperties.class, BeanConfig.class,
            RecordApi.class, PatchApi.class, CopyRecordReferencesApi.class, QueryApi.class,
            HealthCheckApi.class, InfoApi.class, ReplayApi.class, GlobalExceptionMapper.class,
            QueryServiceImpl.class, RecordServiceImpl.class, EncodeDecode.class, SchemaEndpointsConfig.class})
    static class OpenApiTestConfiguration {
        @Bean
        SecurityFilterChain storageOpenApiTestSecurity(HttpSecurity http) throws Exception {
            var records = PathPatternRequestMatcher.withDefaults().matcher("/records/**");
            return http.csrf(csrf -> csrf.ignoringRequestMatchers(records))
                    .authorizeHttpRequests(requests -> requests
                            .requestMatchers("/api-docs/**", "/api-docs.yaml", "/records/**").permitAll()
                            .anyRequest().denyAll()).build();
        }
    }
}
