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

import edu.iu.uits.lms.canvas.model.Account;
import edu.iu.uits.lms.canvas.model.CanvasTerm;
import edu.iu.uits.lms.canvas.model.Course;
import edu.iu.uits.lms.canvas.services.AccountService;
import edu.iu.uits.lms.canvas.services.CourseService;
import edu.iu.uits.lms.hierarchyresourcemanager.config.ToolConfig;
import edu.iu.uits.lms.hierarchyresourcemanager.handler.ApplyCourseTemplateMessageHandler;
import edu.iu.uits.lms.iuonly.model.HierarchyResource;
import edu.iu.uits.lms.iuonly.model.StoredFile;
import edu.iu.uits.lms.iuonly.repository.HierarchyResourceRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The LTI apply path may only apply a template offered to the course: one stored on the course's account or an ancestor
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class NodeManagerServiceApplyTemplateTest {

   private static final String COURSE_ID = "1234";
   private static final String ACCOUNT_ID = "20";
   private static final Long OFFERED_TEMPLATE_ID = 5L;
   private static final Long OTHER_TEMPLATE_ID = 99L;

   @Mock
   private CourseService courseService;

   @Mock
   private AccountService accountService;

   @Mock
   private HierarchyResourceRepository hierarchyResourceRepository;

   @Mock
   private ApplyCourseTemplateMessageHandler applyCourseTemplateMessageHandler;

   @Mock
   private ToolConfig toolConfig;

   @InjectMocks
   private NodeManagerService nodeManagerService;

   @BeforeEach
   public void setup() {
      CanvasTerm term = new CanvasTerm();
      term.setSisTermId("4258");

      Course course = new Course();
      course.setId(COURSE_ID);
      course.setAccountId(ACCOUNT_ID);
      course.setWorkflowState("unpublished");
      course.setTerm(term);
      when(courseService.getCourse(COURSE_ID)).thenReturn(course);

      Account root = new Account();
      root.setId("1");
      root.setName("IU");
      Account dept = new Account();
      dept.setId(ACCOUNT_ID);
      dept.setName("Dept");
      when(accountService.getAccount(ACCOUNT_ID)).thenReturn(dept);
      when(accountService.getParentAccounts(ACCOUNT_ID)).thenReturn(List.of(root));

      when(hierarchyResourceRepository.findByNode("IU")).thenReturn(List.of(template(OFFERED_TEMPLATE_ID, "IU")));
      when(hierarchyResourceRepository.findByNode("Dept")).thenReturn(List.of());
      when(hierarchyResourceRepository.findById(anyLong())).thenAnswer(inv ->
            Optional.of(template(inv.getArgument(0), "Elsewhere")));

      when(applyCourseTemplateMessageHandler.handleMessage(anyString(), anyString(), anyString(), any(), anyBoolean(),
            anyLong(), anyString(), anyString(), any(), any())).thenReturn(true);
   }

   @Test
   public void appliesTemplateOfferedToCourse() {
      ResponseEntity response = nodeManagerService.applyTemplateToCourse(COURSE_ID, OFFERED_TEMPLATE_ID, "HRM_APPLY", "instructor");

      Assertions.assertEquals(HttpStatus.OK, response.getStatusCode());
      verify(applyCourseTemplateMessageHandler).handleMessage(eq(COURSE_ID), anyString(), anyString(), any(), anyBoolean(),
            eq(OFFERED_TEMPLATE_ID), anyString(), anyString(), any(), any());
   }

   @Test
   public void refusesTemplateNotOfferedToCourse() {
      ResponseEntity response = nodeManagerService.applyTemplateToCourse(COURSE_ID, OTHER_TEMPLATE_ID, "HRM_APPLY", "instructor");

      Assertions.assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
      verify(courseService, never()).updateCourseFrontPage(anyString(), anyString());
      verify(applyCourseTemplateMessageHandler, never()).handleMessage(anyString(), anyString(), anyString(), any(), anyBoolean(),
            anyLong(), anyString(), anyString(), any(), any());
   }

   @Test
   public void refusesWhenCourseHasNoTemplates() {
      when(hierarchyResourceRepository.findByNode("IU")).thenReturn(List.of());

      ResponseEntity response = nodeManagerService.applyTemplateToCourse(COURSE_ID, OFFERED_TEMPLATE_ID, "HRM_APPLY", "instructor");

      Assertions.assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
      verify(courseService, never()).updateCourseFrontPage(anyString(), anyString());
   }

   private static HierarchyResource template(Long id, String node) {
      StoredFile storedFile = new StoredFile();
      storedFile.setId(id);
      storedFile.setDisplayName("template.imscc");

      HierarchyResource resource = new HierarchyResource();
      resource.setId(id);
      resource.setNode(node);
      resource.setStoredFile(storedFile);
      return resource;
   }
}
