package com.scare.backend.domain.user;

import com.scare.backend.domain.user.dto.PasswordChangeRequest;
import com.scare.backend.domain.user.dto.ProfileUpdateRequest;
import com.scare.backend.domain.user.dto.UserProfileResponse;
import com.scare.backend.global.error.ErrorResponse;
import com.scare.backend.global.security.JwtPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users", description = "본인 프로필 및 계정 관리")
@ApiResponses({
        @ApiResponse(responseCode = "401", description = "인증 필요 또는 유효하지 않은 토큰",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "403", description = "탈퇴한 사용자",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "500", description = "서버 오류",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
public class UserController {
    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping("/me")
    @Operation(summary = "내 프로필 조회")
    @ApiResponse(responseCode = "200", description = "현재 사용자 프로필",
            content = @Content(schema = @Schema(implementation = UserProfileResponse.class)))
    public UserProfileResponse getMe(
            @Parameter(hidden = true) @AuthenticationPrincipal JwtPrincipal principal) {
        return service.getMe(principal);
    }

    @PatchMapping("/me")
    @Operation(summary = "내 프로필 수정", description = "null 또는 생략한 필드는 기존 값을 유지합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "수정된 사용자 프로필",
                    content = @Content(schema = @Schema(implementation = UserProfileResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 프로필 입력",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public UserProfileResponse updateProfile(
            @Parameter(hidden = true) @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ProfileUpdateRequest request) {
        return service.updateProfile(principal, request);
    }

    @PatchMapping("/me/password")
    @Operation(summary = "비밀번호 변경", description = "비밀번호 변경 후 모든 기기의 RefreshToken을 삭제합니다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "변경 및 RefreshToken 삭제 완료", content = @Content),
            @ApiResponse(responseCode = "400", description = "비밀번호 형식 오류, 현재 비밀번호 불일치 또는 동일한 새 비밀번호",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<Void> changePassword(
            @Parameter(hidden = true) @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody PasswordChangeRequest request) {
        service.changePassword(principal, request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    @Operation(summary = "회원 탈퇴", description = "사용자를 WITHDRAWN으로 변경하고 모든 RefreshToken을 삭제합니다.")
    @ApiResponse(responseCode = "204", description = "탈퇴 및 RefreshToken 삭제 완료", content = @Content)
    public ResponseEntity<Void> withdraw(
            @Parameter(hidden = true) @AuthenticationPrincipal JwtPrincipal principal) {
        service.withdraw(principal);
        return ResponseEntity.noContent().build();
    }
}
