package com.anshkapil.linkedInProject.postsService.dto;

import lombok.AccessLevel;
import lombok.Data;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PostDto {
    Long id;
    String content;
    String imageUrl;
    Long userId;
    LocalDateTime createdAt;
}
