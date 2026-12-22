package edu.iu.uits.lms.hierarchyresourcemanager;

/*-
 * #%L
 * lms-lti-hierarchyresourcemanager
 * %%
 * Copyright (C) 2015 - 2026 Indiana University
 * %%
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 * 
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 * 
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 * 
 * 3. Neither the name of the Indiana University nor the names of its contributors
 *    may be used to endorse or promote products derived from this software without
 *    specific prior written permission.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 * INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 * BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
 * OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED
 * OF THE POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */

import edu.iu.uits.lms.hierarchyresourcemanager.services.NodeManagerService;
import edu.iu.uits.lms.iuonly.model.HierarchyResource;
import edu.iu.uits.lms.lti.config.TestUtils;
import lombok.extern.slf4j.Slf4j;
import nl.altindag.log.LogCaptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.metrics.buffering.BufferingApplicationStartup;
import org.springframework.boot.health.autoconfigure.actuate.endpoint.HealthEndpointAutoConfiguration;
import org.springframework.boot.health.autoconfigure.contributor.HealthContributorAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import uk.ac.ox.ctl.lti13.ags.DeepLinkService;
import uk.ac.ox.ctl.lti13.ags.LineItemService;
import uk.ac.ox.ctl.lti13.ags.ResultService;
import uk.ac.ox.ctl.lti13.ags.ScoreService;
import uk.ac.ox.ctl.lti13.nrps.NamesRoleService;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the LMS-enhanced IT12 authorization logging for a secured REST call.
 * Only runs when built with the it12 maven profile (mvn clean install -P it12), since it needs the AuditLogger
 * class on the classpath; otherwise it is skipped.
 */
@SpringBootTest(classes = {WebApplication.class},
        properties = {"oauth.tokenprovider.url=http://foo", "lms.rabbitmq.queue_env_suffix=CI",
                "lms.rabbitmq.address.dev=amqp://localhost", "lms.rabbitmq.username.dev=user",
                "lms.rabbitmq.password.dev=pass", "lms.rabbitmq.virtualHost.dev=/",
                "spring.rabbitmq.listener.simple.auto-startup=false",
                "canvas.host=asdf", "lti.errorcontact.name=asdf", "lti.errorcontact.link=asdf",
                "lms.swagger.cors.origin=123", "lms.js.cors.origin=123",
                "lms.db.poolType=", "canvas.token=1234", "catalog.token=1234"})
@AutoConfigureMockMvc
@ActiveProfiles({"it12", "swagger"})
@EnableAutoConfiguration(exclude = {HealthContributorAutoConfiguration.class, HealthEndpointAutoConfiguration.class})
@AutoConfigureTestDatabase
@Slf4j
public class It12LoggingTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NodeManagerService nodeManagerService;

    @MockitoBean
    private NamesRoleService namesRoleService;

    // As of lms-embedded-services 7.1.x, LtiClientConfig eagerly builds real LineItemService/ScoreService/
    // ResultService/DeepLinkService beans that call Lti13Service.getJKS(), which needs a real signing keypair
    // from the LTI_KEY_PAIRS table - not present in the test H2 database. Mock them out so context load
    // doesn't try to construct the real ones.
    @MockitoBean
    private LineItemService lineItemService;

    @MockitoBean
    private ScoreService scoreService;

    @MockitoBean
    private ResultService resultService;

    @MockitoBean
    private DeepLinkService deepLinkService;

    @MockitoBean
    private BufferingApplicationStartup bufferingApplicationStartup;

    @Test
    public void testLmsEnhancementToIt12LogExistence() throws Exception {
        final String auditLoggerClassName = "edu.iu.es.esi.audit.AuditLogger";
        Class<?> clazz = null;

        try {
            clazz = Class.forName(auditLoggerClassName);
        } catch (ClassNotFoundException classNotFoundException) {
            log.info("Skipping test because AuditLogger not found");
        }

        Assumptions.assumeTrue(clazz != null);

        try (LogCaptor logCaptor = LogCaptor.forClass(clazz)) {
            final Jwt jwt = createJwtToken("asdf");

            final Collection<GrantedAuthority> authorities = AuthorityUtils.createAuthorityList("SCOPE_lms:rest", "ROLE_LMS_REST_ADMINS");
            final JwtAuthenticationToken token = new JwtAuthenticationToken(jwt, authorities);

            HierarchyResource hierarchyResource = new HierarchyResource();
            hierarchyResource.setId(1L);
            hierarchyResource.setDisplayName("Template");

            Mockito.when(nodeManagerService.getClosestDefaultTemplateForSisCourse("1234")).thenReturn(hierarchyResource);

            final String uriToCall = "/rest/hrm/iuSiteId/1234";

            mvc.perform(get(uriToCall)
                            .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                            .contentType(MediaType.APPLICATION_JSON)
                            .with(authentication(token)))
                    .andExpect(status().isOk());

            final List<String> it12LogEntries = logCaptor.getInfoLogs();

            Assertions.assertNotNull(it12LogEntries);
            Assertions.assertEquals(2, it12LogEntries.size());

            // Find the LMS custom log entry and the base IT12 log entry, just in case the order can't be guaranteed
            String lmsIt12LogEntry = null;
            String baseIt12LogEntry = null;

            for (String logEntry : it12LogEntries) {
                if (logEntry.contains("Successful authorization to uri")) {
                    lmsIt12LogEntry = logEntry;
                } else if (logEntry.contains("Successful access to")) {
                    baseIt12LogEntry = logEntry;
                }
            }

            // Verify LMS custom log entry
            Assertions.assertNotNull(lmsIt12LogEntry, "LMS custom log entry should be present");
            Assertions.assertTrue(lmsIt12LogEntry.contains("\"type\":\"successful authorization\""));
            Assertions.assertTrue(lmsIt12LogEntry.contains("\"user\":\"asdf\""));
            Assertions.assertTrue(lmsIt12LogEntry.contains("\"ipAddress\":\"127.0.0.1\""));
            Assertions.assertTrue(lmsIt12LogEntry.contains("\"message\":\"Successful authorization to uri " + uriToCall +
                    " as asdf with clientId asdf with audience [aud1, aud2] and authorities [LMS_REST_ADMINS] and scopes [lms:rest]\""));

            // Verify base IT12 log entry
            Assertions.assertNotNull(baseIt12LogEntry, "Base IT12 log entry should be present");
            Assertions.assertTrue(baseIt12LogEntry.contains("\"type\":\"successful authorization\""));
            Assertions.assertTrue(baseIt12LogEntry.contains("\"user\":\"asdf\""));
            Assertions.assertTrue(baseIt12LogEntry.contains("\"ipAddress\":\"127.0.0.1\""));
            Assertions.assertTrue(baseIt12LogEntry.contains("\"message\":\"Successful access to " + uriToCall + "\""));
        }
    }

    public static Jwt createJwtToken(String client) {
        return Jwt.withTokenValue("fake-token")
                .header("typ", "JWT")
                .claim("user_name", client)
                .claim("client_id", client)
                .audience(List.of("aud1", "aud2"))
                .notBefore(Instant.now())
                .expiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .subject(client)
                .build();
    }
}
