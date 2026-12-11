package com.viescloud.hearth.household;

public enum HouseholdRole {

	OWNER, MAINTAINER, MEMBER;

	/** Owners and maintainers manage the household: members, profiles, and later connections and kiosks. */
	public boolean canManage() {
		return this != MEMBER;
	}

}
