package com.flightplatform.backend.exception;

import com.flightplatform.backend.dto.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.time.LocalDateTime;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {
 @ExceptionHandler(AuthenticationException.class) public ResponseEntity<ApiErrorResponse> unauthenticated(AuthenticationException e,HttpServletRequest r){return error(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED","Invalid email or password",r,List.of());}
 @ExceptionHandler(AccessDeniedException.class) public ResponseEntity<ApiErrorResponse> forbidden(AccessDeniedException e,HttpServletRequest r){return error(HttpStatus.FORBIDDEN,"FORBIDDEN","You are not authorized to access this resource",r,List.of());}
 @ExceptionHandler(ResourceNotFoundException.class) public ResponseEntity<ApiErrorResponse> notFound(ResourceNotFoundException e,HttpServletRequest r){return error(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND",e.getMessage(),r,List.of());}
 @ExceptionHandler(DuplicateResourceException.class) public ResponseEntity<ApiErrorResponse> duplicate(DuplicateResourceException e,HttpServletRequest r){return error(HttpStatus.CONFLICT,"DUPLICATE_RESOURCE",e.getMessage(),r,List.of());}
 @ExceptionHandler(InvalidOperationException.class) public ResponseEntity<ApiErrorResponse> invalid(InvalidOperationException e,HttpServletRequest r){return error(HttpStatus.CONFLICT,"INVALID_OPERATION",e.getMessage(),r,List.of());}
 @ExceptionHandler(BusinessRuleException.class) public ResponseEntity<ApiErrorResponse> business(BusinessRuleException e,HttpServletRequest r){return error(HttpStatus.UNPROCESSABLE_ENTITY,"BUSINESS_RULE_VIOLATION",e.getMessage(),r,List.of());}
 @ExceptionHandler(MethodArgumentNotValidException.class) public ResponseEntity<ApiErrorResponse> validation(MethodArgumentNotValidException e,HttpServletRequest r){var fields=e.getBindingResult().getFieldErrors().stream().map(f->new ApiErrorResponse.FieldError(f.getField(),f.getDefaultMessage())).toList();return error(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Request validation failed",r,fields);}
 @ExceptionHandler(ConstraintViolationException.class) public ResponseEntity<ApiErrorResponse> constraints(ConstraintViolationException e,HttpServletRequest r){var fields=e.getConstraintViolations().stream().map(v->new ApiErrorResponse.FieldError(v.getPropertyPath().toString(),v.getMessage())).toList();return error(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Request validation failed",r,fields);}
 @ExceptionHandler({HttpMessageNotReadableException.class,MissingServletRequestParameterException.class,MethodArgumentTypeMismatchException.class}) public ResponseEntity<ApiErrorResponse> malformed(Exception e,HttpServletRequest r){return error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","Request parameters or body are invalid",r,List.of());}
 @ExceptionHandler(DataIntegrityViolationException.class) public ResponseEntity<ApiErrorResponse> conflict(DataIntegrityViolationException e,HttpServletRequest r){return error(HttpStatus.CONFLICT,"DATA_CONFLICT","The request conflicts with existing data",r,List.of());}
 /** P-14: wrong HTTP method or unknown route are client errors, not server errors. */
 @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class) public ResponseEntity<ApiErrorResponse> methodNotAllowed(org.springframework.web.HttpRequestMethodNotSupportedException e,HttpServletRequest r){return error(HttpStatus.METHOD_NOT_ALLOWED,"METHOD_NOT_ALLOWED","This operation is not supported for this resource",r,List.of());}
 @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class) public ResponseEntity<ApiErrorResponse> noRoute(org.springframework.web.servlet.resource.NoResourceFoundException e,HttpServletRequest r){return error(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND","No endpoint matches this request",r,List.of());}
 @ExceptionHandler(Exception.class) public ResponseEntity<ApiErrorResponse> unexpected(Exception e,HttpServletRequest r){return error(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR","An unexpected error occurred",r,List.of());}
 // A-11: errors are always JSON, even when the client only accepts text/csv (manifest export).
 private ResponseEntity<ApiErrorResponse> error(HttpStatus status,String code,String message,HttpServletRequest request,List<ApiErrorResponse.FieldError> fields){return ResponseEntity.status(status).contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(new ApiErrorResponse(LocalDateTime.now(),status.value(),status.getReasonPhrase(),code,message,request.getRequestURI(),fields));}
}
