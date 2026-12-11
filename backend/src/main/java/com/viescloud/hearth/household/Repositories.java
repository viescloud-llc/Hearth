package com.viescloud.hearth.household;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface HouseholdRepository extends JpaRepository<Household, UUID> {

	@Query("select h from Household h where h.discoverable = true and lower(h.name) = lower(?1) order by h.createdAt")
	List<Household> findDiscoverableByName(String name);

}

interface ProfileRepository extends JpaRepository<Profile, UUID> {

	List<Profile> findByHouseholdIdOrderByCreatedAt(UUID householdId);

	List<Profile> findByUserIdOrderByCreatedAt(UUID userId);

	Optional<Profile> findByHouseholdIdAndUserId(UUID householdId, UUID userId);

	Optional<Profile> findByHouseholdIdAndRole(UUID householdId, HouseholdRole role);

	Optional<Profile> findByIdAndHouseholdId(UUID id, UUID householdId);

	long countByHouseholdId(UUID householdId);

}

interface JoinRequestRepository extends JpaRepository<JoinRequest, UUID> {

	List<JoinRequest> findByHouseholdIdAndStateOrderByCreatedAt(UUID householdId, JoinRequest.State state);

	List<JoinRequest> findByUserIdAndStateOrderByCreatedAt(UUID userId, JoinRequest.State state);

	Optional<JoinRequest> findByHouseholdIdAndUserIdAndState(UUID householdId, UUID userId, JoinRequest.State state);

	Optional<JoinRequest> findByIdAndHouseholdIdAndState(UUID id, UUID householdId, JoinRequest.State state);

}
