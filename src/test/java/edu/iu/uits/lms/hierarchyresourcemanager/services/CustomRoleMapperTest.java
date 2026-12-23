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

import edu.iu.uits.lms.hierarchyresourcemanager.config.CustomRoleMapper;
import edu.iu.uits.lms.iuonly.services.AuthorizedUserService;
import edu.iu.uits.lms.lti.LTIConstants;
import edu.iu.uits.lms.lti.repository.DefaultInstructorRoleRepository;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import uk.ac.ox.ctl.lti13.lti.Claims;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class CustomRoleMapperTest {

   private static final String TEACHER_ROLE = "TeacherEnrollment";

   @Mock
   private DefaultInstructorRoleRepository defaultInstructorRoleRepository;

   @Mock
   private AuthorizedUserService authorizedUserService;

   private CustomRoleMapper mapper;

   @BeforeEach
   public void setup() {
      mapper = new CustomRoleMapper(defaultInstructorRoleRepository, authorizedUserService);
      when(defaultInstructorRoleRepository.findInstructorRoles()).thenReturn(List.of(TEACHER_ROLE, LTIConstants.CANVAS_INSTRUCTOR_ROLE));
   }

   @Test
   public void authorizedNodeManagerGetsManagerAuthority() {
      when(authorizedUserService.isAuthorized("manager", "HRM")).thenReturn(true);

      Set<String> authorities = map(launch("manager", false, null));

      Assertions.assertTrue(authorities.contains(CustomRoleMapper.MANAGER_AUTHORITY));
      Assertions.assertTrue(authorities.contains(LTIConstants.INSTRUCTOR_AUTHORITY));
   }

   @Test
   public void unauthorizedNodeManagerDoesNotGetManagerAuthority() {
      when(authorizedUserService.isAuthorized("someone", "HRM")).thenReturn(false);

      Set<String> authorities = map(launch("someone", false, null));

      Assertions.assertFalse(authorities.contains(CustomRoleMapper.MANAGER_AUTHORITY));
      Assertions.assertFalse(authorities.contains(LTIConstants.INSTRUCTOR_AUTHORITY));
   }

   @Test
   public void applyModeInstructorDoesNotGetManagerAuthority() {
      // Even a TPS-authorized user launching the apply tool only gets their real course role
      when(authorizedUserService.isAuthorized("manager", "HRM")).thenReturn(true);

      Set<String> authorities = map(launch("manager", true, TEACHER_ROLE));

      Assertions.assertTrue(authorities.contains(LTIConstants.INSTRUCTOR_AUTHORITY));
      Assertions.assertFalse(authorities.contains(CustomRoleMapper.MANAGER_AUTHORITY));
   }

   private Set<String> map(OidcUserAuthority authority) {
      Collection<? extends GrantedAuthority> mapped = mapper.mapAuthorities(List.of(authority));
      return mapped.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
   }

   private static OidcUserAuthority launch(String loginId, boolean applyMode, String roles) {
      Map<String, Object> custom = new HashMap<>();
      custom.put(LTIConstants.CUSTOM_CANVAS_USER_LOGIN_ID_KEY, loginId);
      if (applyMode) {
         custom.put("is_apply_template_security_mode", "true");
      }
      if (roles != null) {
         custom.put(LTIConstants.CUSTOM_INSTRUCTURE_MEMBERSHIP_ROLES_KEY, roles);
      }

      Map<String, Object> claims = new HashMap<>();
      claims.put("sub", loginId);
      claims.put(Claims.CUSTOM, custom);

      OidcIdToken idToken = new OidcIdToken("token", Instant.now(), Instant.now().plusSeconds(60), claims);
      return new OidcUserAuthority(LTIConstants.BASE_USER_AUTHORITY, idToken, null);
   }
}
