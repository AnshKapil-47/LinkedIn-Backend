package com.codingshuttle.linkedInProject.postsService.dto;

import lombok.AccessLevel;
import lombok.Data;
import lombok.experimental.FieldDefaults;

@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PostCreateRequestDto {
    String content;
}
