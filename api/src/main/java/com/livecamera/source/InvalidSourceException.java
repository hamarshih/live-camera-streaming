package com.livecamera.source;

/** The message is written for the person who entered the camera URL. */
public class InvalidSourceException extends RuntimeException {

	public InvalidSourceException(String message) {
		super(message);
	}

}
