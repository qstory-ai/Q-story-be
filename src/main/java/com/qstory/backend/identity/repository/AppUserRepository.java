package com.qstory.backend.identity.repository;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.OAuthProvider;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    /** 로그인·비밀번호 재설정 요청 - 탈퇴한 계정은 없는 계정과 같다. */
    Optional<AppUser> findByLoginIdAndDeletedAtIsNull(String loginId);

    boolean existsByLoginId(String loginId);

    /**
     * 탈퇴하지 않은 계정 중 이 이메일(소문자)을 쓰는 계정이 있는지(158). 가입 이메일 인증과 새 가입에서 중복을 막을 때 쓴다.
     * 예전 계정은 대소문자가 섞여 있을 수 있어 lower로 비교한다.
     */
    @org.springframework.data.jpa.repository.Query("select count(u) > 0 from AppUser u "
            + "where lower(u.email) = :email and u.deletedAt is null")
    boolean existsActiveEmail(@org.springframework.data.repository.query.Param("email") String email);

    org.springframework.data.domain.Page<AppUser> findByQaAccessStatusIsNotNullAndDeletedAtIsNullOrderByQaRequestedAtDesc(
            org.springframework.data.domain.Pageable pageable);

    /** 탈퇴(소프트 삭제)된 계정을 제외하고 조회한다 - me()/updateProfile()/changePassword()/deleteAccount()가 사용. */
    Optional<AppUser> findByIdAndDeletedAtIsNull(UUID id);

    /** 한 학부모의 동시 요청(반 코드 가입을 두 번 누르는 등)을 직렬화한다 - 아이 프로필·학생 행이 둘 생기지 않게. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from AppUser u where u.id = :id and u.deletedAt is null")
    Optional<AppUser> lockActiveById(@org.springframework.data.repository.query.Param("id") UUID id);

    /** 소셜 로그인 - 탈퇴한 계정은 없는 계정과 같다. */
    Optional<AppUser> findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(
            OAuthProvider oauthProvider, String oauthSubject);

    /**
     * 실제 삭제·익명화(AccountErasureService)가 생기기 전에 탈퇴한 계정 - 탈퇴했지만 이메일이 아직 익명화 주소가
     * 아니다(LegacyDeletedAccountCleanupService).
     */
    @org.springframework.data.jpa.repository.Query("select u from AppUser u where u.deletedAt is not null "
            + "and (u.email is null or u.email not like '%@deleted.invalid') order by u.deletedAt")
    List<AppUser> findLegacyDeletedAccounts();

    @org.springframework.data.jpa.repository.Query("select count(u) from AppUser u where u.deletedAt is not null "
            + "and (u.email is null or u.email not like '%@deleted.invalid')")
    long countLegacyDeletedAccounts();

    /**
     * 기관에 속한 특정 역할의 첫 사용자 - DIRECTOR는 조직당 하나뿐이라는 불변식(Organization
     * 클래스 헤더 참고)을 활용해 owning director를 찾을 때 쓴다. 데이터에 예상치 못한 중복이
     * 있어도 예외 대신 첫 하나를 반환하도록 findFirst를 쓴다.
     */
    Optional<AppUser> findFirstByOrganization_IdAndRoleAndDeletedAtIsNull(UUID organizationId, Role role);

    /**
     * 새 계정을 저장하고 unique 제약 위반(주로 login_id 중복)을 LOGIN_ID_ALREADY_REGISTERED로 변환한다.
     * save가 아니라 saveAndFlush인 이유: INSERT가 커밋 시점까지 지연될 수 있어, 여기서 flush해야
     * 제약 위반을 동기적으로 catch할 수 있다.
     */
    default AppUser saveOrThrowDuplicate(AppUser user, String safeDetail) {
        try {
            return saveAndFlush(user);
        } catch (DataIntegrityViolationException collision) {
            throw ApiException.contractError(ErrorCode.LOGIN_ID_ALREADY_REGISTERED, safeDetail);
        }
    }
}
