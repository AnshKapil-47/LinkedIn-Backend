package com.anshkapil.linkedInProject.ConnectionsService.service;

import com.anshkapil.linkedInProject.ConnectionsService.auth.AuthContextHolder;
import com.anshkapil.linkedInProject.ConnectionsService.entity.Person;
import com.anshkapil.linkedInProject.ConnectionsService.exception.BadRequestException;
import com.anshkapil.linkedInProject.ConnectionsService.exception.ResourceNotFoundException;
import com.anshkapil.linkedInProject.ConnectionsService.repository.PersonRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class ConnectionsService {

    private final PersonRepository personRepository;

    public List<Person> getFirstDegreeConnectionsOfUser(Long userId){
        log.info("Getting first degree connections of user with ID: {}",userId);

        return personRepository.getFirstDegreeConnections(userId);
    }

    public void sendConnectionRequest(Long receiverId){
        Long senderId = AuthContextHolder.getCurrentUserId();
        log.info("sending connection request with senderId: {}, receiverId: {}",senderId,receiverId);

        if(senderId.equals(receiverId)){
            throw new BadRequestException("Both sender and receiver are same");
        }

        boolean alreadySentRequest = personRepository.connectionRequestExists(senderId,receiverId);
        if(alreadySentRequest){
            throw new RuntimeException("Connection request already exists, cannot send again");
        }

        boolean alreadyConnected = personRepository.alreadyConnected(senderId,receiverId);
        if(alreadyConnected){
            throw new RuntimeException("Already connected users, cannot add connection request");
        }

        boolean requestSaved = personRepository.addConnectionRequest(senderId,receiverId);
        if(!requestSaved){
            throw new ResourceNotFoundException("Cannot send connection request, no person found for senderId: "
                    + senderId + " or receiverId: " + receiverId);
        }
        log.info("Successfully sent the connection request");
    }

    public void acceptConnectionRequest(Long senderId){
        Long receiverId = AuthContextHolder.getCurrentUserId();
        log.info("Accepting a connection request with senderId: {}, receiverId: {}",senderId,receiverId);

        if(senderId.equals(receiverId)){
            throw new RuntimeException("Both sender and receiver are same");
        }

        boolean alreadyConnected = personRepository.alreadyConnected(senderId,receiverId);
        if(alreadyConnected){
            throw new RuntimeException("Already connected users, cannot accept connection request");
        }

        boolean alreadySentRequest = personRepository.connectionRequestExists(senderId,receiverId);
        if(!alreadySentRequest){
            throw new RuntimeException("No Connection request exists, cannot accept without request");
        }

        personRepository.acceptConnectionRequest(senderId,receiverId);
        log.info("Successfully accepted the connection request with senderId: {}, receiverId: {}",senderId,receiverId);
    }

    public void rejectConnectionRequest(Long senderId) {
        Long receiverId = AuthContextHolder.getCurrentUserId();
        log.info("Rejecting a connection request with senderId: {}, receiverId: {}", senderId, receiverId);

        if (senderId.equals(receiverId)) {
            throw new RuntimeException("Both sender and receiver are same");
        }

        boolean alreadySentRequest = personRepository.connectionRequestExists(senderId,receiverId);
        if(!alreadySentRequest){
            throw new RuntimeException("No Connection request exists, cannot reject it");
        }

        personRepository.rejectConnectionRequest(senderId,receiverId);
        log.info("Successfully rejected the connection request with senderId: {}, receiverId: {}",senderId,receiverId);
    }
}
