package com.ayushstwt.mcphub.constants;

/** Only PENDING can change, apart from an APPROVED call that is refused after all before it is executed. */
public enum ApprovalStatus {

	PENDING, APPROVED, DENIED, EXPIRED, CANCELLED

}
