package edu.iu.uits.lms.hierarchyresourcemanager.services;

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

import edu.iu.uits.lms.canvas.services.TermService;
import edu.iu.uits.lms.hierarchyresourcemanager.config.CustomRoleMapper;
import edu.iu.uits.lms.hierarchyresourcemanager.config.SecurityConfig;
import edu.iu.uits.lms.hierarchyresourcemanager.config.ToolConfig;
import edu.iu.uits.lms.hierarchyresourcemanager.rest.ToolRestController;
import edu.iu.uits.lms.iuonly.model.HierarchyResource;
import edu.iu.uits.lms.iuonly.services.AuthorizedUserService;
import edu.iu.uits.lms.lti.LTIConstants;
import edu.iu.uits.lms.lti.config.TestUtils;
import edu.iu.uits.lms.lti.controller.InvalidTokenContextException;
import edu.iu.uits.lms.lti.repository.DefaultInstructorRoleRepository;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import uk.ac.ox.ctl.lti13.security.oauth2.client.lti.authentication.OidcAuthenticationToken;

import java.util.List;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may call the /app/tool/** endpoints. Node-manager endpoints require the HRM manager authority (TPS-authorized
 * node manager launch); the apply endpoints require an instructor in the launched course. A plain OIDC_USER session,
 * or an apply-mode instructor, must not reach the manager endpoints.
 */
@WebMvcTest(controllers = ToolRestController.class, properties = {"oauth.tokenprovider.url=http://foo"})
@ContextConfiguration(classes = {ToolRestController.class, SecurityConfig.class, ToolConfig.class, MethodSecurityTestConfig.class})
public class ToolRestControllerSecurityTest {

   private static final String COURSE_ID = "1234";

   @Autowired
   private MockMvc mvc;

   @MockitoBean
   private NodeManagerService nodeManagerService;

   @MockitoBean
   private NodeHierarchyRealtimeService nodeHierarchyRealtimeService;

   @MockitoBean
   private TermService termService;

   @MockitoBean
   private AuthorizedUserService authorizedUserService;

   @MockitoBean
   private DefaultInstructorRoleRepository defaultInstructorRoleRepository;

   @MockitoBean
   private ClientRegistrationRepository clientRegistrationRepository;

   private static OidcAuthenticationToken baseUserToken() {
      return TestUtils.buildToken("baseUser", COURSE_ID, LTIConstants.BASE_USER_AUTHORITY);
   }

   private static OidcAuthenticationToken applyInstructorToken() {
      return TestUtils.buildToken("instructor", COURSE_ID, LTIConstants.INSTRUCTOR_AUTHORITY);
   }

   private static OidcAuthenticationToken managerToken() {
      // Node manager launches come from account navigation, so there is no course id
      return TestUtils.buildToken("manager", null, CustomRoleMapper.MANAGER_AUTHORITY);
   }

   /**
    * Every manager-only endpoint, with enough parameters that the request reaches the controller method
    */
   static Stream<Arguments> managerOnlyRequests() {
      MockMultipartFile file = new MockMultipartFile("templateFileInput", "template.imscc",
            MediaType.APPLICATION_OCTET_STREAM_VALUE, new byte[]{1, 2, 3});
      String syllabusJson = "{\"nodeName\":\"IU\",\"strm\":\"4258\"}";

      return Stream.of(
            Arguments.of("GET hierarchy", get("/app/tool/hierarchy")),
            Arguments.of("GET template nodes", get("/app/tool/template/nodes/IU")),
            Arguments.of("GET syllabus node", get("/app/tool/syllabus/node/IU/4258")),
            Arguments.of("POST template submit", templateFormParams(multipart("/app/tool/template/submit").file(file))),
            Arguments.of("POST template update", templateFormParams(multipart("/app/tool/template/1/update"))),
            Arguments.of("POST template delete", post("/app/tool/template/delete").param("templateId", "1")),
            Arguments.of("POST template defaultchange", post("/app/tool/template/defaultchange")
                  .param("templateId", "1").param("enableDefault", "true")),
            Arguments.of("POST syllabus submit", post("/app/tool/syllabus/submit")
                  .contentType(MediaType.APPLICATION_JSON).content(syllabusJson)),
            Arguments.of("POST syllabus delete", post("/app/tool/syllabus/delete")
                  .contentType(MediaType.APPLICATION_JSON).content(syllabusJson)),
            Arguments.of("GET syllabus preview", get("/app/tool/syllabus/preview/" + COURSE_ID)),
            Arguments.of("GET syllabus terms", get("/app/tool/syllabus/terms"))
      );
   }

   private static <B extends AbstractMockHttpServletRequestBuilder<B>> B templateFormParams(B builder) {
      return builder.param("nodeName", "IU").param("displayName", "name").param("contactName", "contact")
            .param("contactUsername", "user").param("ccUrl", "url").param("description", "desc")
            .param("sourceCourseId", "1").param("sponsor", "sponsor");
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("managerOnlyRequests")
   public void managerEndpointsDenyBaseUser(String name, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
      mvc.perform(request.header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(baseUserToken())))
            .andExpect(status().isForbidden());

      verifyNoInteractions(nodeManagerService, nodeHierarchyRealtimeService, termService);
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("managerOnlyRequests")
   public void managerEndpointsDenyApplyModeInstructor(String name, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
      mvc.perform(request.header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(applyInstructorToken())))
            .andExpect(status().isForbidden());

      verifyNoInteractions(nodeManagerService, nodeHierarchyRealtimeService, termService);
   }

   @Test
   public void managerCanDeleteTemplate() throws Exception {
      HierarchyResource resource = new HierarchyResource();
      resource.setId(1L);
      when(nodeManagerService.getTemplate(1L)).thenReturn(resource);

      mvc.perform(post("/app/tool/template/delete").param("templateId", "1")
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(managerToken())))
            .andExpect(status().isOk());

      verify(nodeManagerService).deleteTemplate(resource);
   }

   @Test
   public void managerCanGetHierarchy() throws Exception {
      when(nodeHierarchyRealtimeService.getFlattenedHierarchy()).thenReturn(List.of("IU", "IU > BL"));

      mvc.perform(get("/app/tool/hierarchy")
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(authentication(managerToken())))
            .andExpect(status().isOk());
   }

   @Test
   public void applyModeInstructorCanApplyTemplateToOwnCourse() throws Exception {
      when(nodeManagerService.applyTemplateToCourse(eq(COURSE_ID), eq(5L), anyString(), anyString()))
            .thenReturn(ResponseEntity.ok("Request has been sent for template processing"));

      mvc.perform(post("/app/tool/template/apply/{courseId}/{templateId}", COURSE_ID, 5L)
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(applyInstructorToken())))
            .andExpect(status().isOk());
   }

   @Test
   public void applyTemplateDeniesBaseUser() throws Exception {
      mvc.perform(post("/app/tool/template/apply/{courseId}/{templateId}", COURSE_ID, 5L)
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(baseUserToken())))
            .andExpect(status().isForbidden());

      verify(nodeManagerService, never()).applyTemplateToCourse(anyString(), anyLong(), anyString(), anyString());
   }

   @Test
   public void applyTemplateDeniesOtherCourse() {
      ServletException e = Assertions.assertThrows(ServletException.class, () ->
            mvc.perform(post("/app/tool/template/apply/{courseId}/{templateId}", "9999", 5L)
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(csrf()).with(authentication(applyInstructorToken()))));

      Assertions.assertInstanceOf(InvalidTokenContextException.class, e.getCause());
      verify(nodeManagerService, never()).applyTemplateToCourse(anyString(), anyLong(), anyString(), anyString());
   }

   @Test
   public void templatesForCourseDeniesBaseUser() throws Exception {
      mvc.perform(get("/app/tool/hierarchy/{courseId}", COURSE_ID)
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(authentication(baseUserToken())))
            .andExpect(status().isForbidden());

      verifyNoInteractions(nodeManagerService);
   }

   @Test
   public void templatesForCourseDeniesOtherCourse() throws Exception {
      ServletException e = Assertions.assertThrows(ServletException.class, () ->
            mvc.perform(get("/app/tool/hierarchy/{courseId}", "9999")
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(authentication(applyInstructorToken()))));

      Assertions.assertInstanceOf(InvalidTokenContextException.class, e.getCause());
      verify(nodeManagerService, never()).getAvailableTemplatesForCanvasCourse(any());
   }

   @Test
   public void templatesForCourseAllowsInstructorInCourse() throws Exception {
      mvc.perform(get("/app/tool/hierarchy/{courseId}", COURSE_ID)
                  .header(HttpHeaders.USER_AGENT, TestUtils.defaultUseragent())
                  .with(authentication(applyInstructorToken())))
            .andExpect(status().isOk());

      verify(nodeManagerService).getAvailableTemplatesForCanvasCourse(COURSE_ID);
   }
}
