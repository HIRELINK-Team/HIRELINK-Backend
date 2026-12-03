package com.hirelink.global.exception;

public class D10HiringAccessRestrictedException extends RuntimeException {

	public D10HiringAccessRestrictedException() {
		super("D-10 체류자격에서는 추천·지원·채용 제안 기능을 이용할 수 없습니다.");
	}
}
