package com.hirelink.global.exception;

public class VisaExpiryAccessRestrictedException extends RuntimeException {

	public VisaExpiryAccessRestrictedException() {
		super("체류기간 갱신이 필요합니다. 유효한 등록증 정보를 갱신한 후 다시 이용해주세요.");
	}
}
