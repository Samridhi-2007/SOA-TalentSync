package com.klu.recruitement_service;

import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController @RequestMapping("/api/recruitment")
public class RecruitmentController {
 private final ApplicationClient applications;
 public RecruitmentController(ApplicationClient applications){this.applications=applications;}
 @GetMapping("/health") public Map<String,String> health(){return Map.of("service","Recruitment Service","status","running");}
 @GetMapping("/pipeline") public Map<String,Long> pipeline(){
  try {
   return applications.pipeline();
  } catch (FeignException exception) {
   throw new ResponseStatusException(
           HttpStatus.SERVICE_UNAVAILABLE,
           "Application service is unavailable",
           exception
   );
  }
 }
}
