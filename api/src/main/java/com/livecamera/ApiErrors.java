package com.livecamera;

import com.livecamera.camera.CameraService.CameraLimitException;
import com.livecamera.camera.CameraService.CameraNotFoundException;
import com.livecamera.camera.CameraService.DuplicateCameraException;
import com.livecamera.media.PlaybackService.NotLiveException;
import com.livecamera.source.InvalidSourceException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns failures into RFC 9457 problem responses whose detail can be shown to the user. */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

	@ExceptionHandler
	ProblemDetail invalidSource(InvalidSourceException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
		problem.setProperty("field", "url");
		return problem;
	}

	@ExceptionHandler
	ProblemDetail notFound(CameraNotFoundException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
	}

	@ExceptionHandler({ CameraLimitException.class, NotLiveException.class })
	ProblemDetail conflict(RuntimeException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
	}

	@ExceptionHandler
	ProblemDetail duplicate(DuplicateCameraException ex) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
		problem.setProperty("duplicateOf", ex.existingName());
		return problem;
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		FieldError error = ex.getBindingResult().getFieldErrors().getFirst();
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, error.getDefaultMessage());
		problem.setProperty("field", error.getField());
		return ResponseEntity.status(status).headers(headers).body(problem);
	}

}
