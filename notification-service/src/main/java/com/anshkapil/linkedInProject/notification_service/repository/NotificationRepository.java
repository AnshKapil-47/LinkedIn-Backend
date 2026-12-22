package com.anshkapil.linkedInProject.notification_service.repository;

import com.anshkapil.linkedInProject.notification_service.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification,Long> {
}
