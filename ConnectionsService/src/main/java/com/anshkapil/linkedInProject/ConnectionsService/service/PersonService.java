package com.anshkapil.linkedInProject.ConnectionsService.service;

import com.anshkapil.linkedInProject.ConnectionsService.repository.PersonRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class PersonService {

    private final PersonRepository personRepository;

    public void createPerson(Long userId, String name){
        personRepository.createOrUpdatePerson(userId,name);
    }
}
