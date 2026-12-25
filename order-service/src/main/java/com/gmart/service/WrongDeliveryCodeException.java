package com.gmart.service;

import com.gmart.web.BusinessException;

/** The rider's code was refused. Doesn't undo the transaction, so the wrong try stays counted. */
public class WrongDeliveryCodeException extends BusinessException {

    public WrongDeliveryCodeException(String message, int status) {
        super(message, status);
    }
}
