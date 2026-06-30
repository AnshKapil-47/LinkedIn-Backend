package com.codingshuttle.linkedInProject.postsService.exceptions;

public class BadRequestException extends RuntimeException{

    public BadRequestException(String message){
        super(message);
    }
}
