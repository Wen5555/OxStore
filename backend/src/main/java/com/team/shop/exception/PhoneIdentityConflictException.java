package com.team.shop.exception;

/**
 * The number cannot be attributed to one account until a person has looked at it (409). Agent checkout turns this into
 * 409 INVALID_PARAMS at $.buyer.phone.
 */
public class PhoneIdentityConflictException extends StateConflictException {
    public PhoneIdentityConflictException() {
        super("该手机号的账号资料有冲突，请联系商城核实", 40919);
    }
}
