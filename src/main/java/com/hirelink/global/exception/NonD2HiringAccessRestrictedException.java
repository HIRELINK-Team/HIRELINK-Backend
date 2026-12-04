package com.hirelink.global.exception;

public class NonD2HiringAccessRestrictedException extends RuntimeException {

	public NonD2HiringAccessRestrictedException() {
		super("D-2 외 체류자격에서는 추천·지원·채용 제안 기능을 이용할 수 없습니다.");
	}
}
