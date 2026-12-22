package com.anshkapil.linkedInProject.postsService.service;

import com.anshkapil.linkedInProject.postsService.auth.AuthContextHolder;
import com.anshkapil.linkedInProject.postsService.entity.Post;
import com.anshkapil.linkedInProject.postsService.entity.PostLike;
import com.anshkapil.linkedInProject.postsService.event.PostLiked;
import com.anshkapil.linkedInProject.postsService.exceptions.BadRequestException;
import com.anshkapil.linkedInProject.postsService.exceptions.ResourceNotFoundException;
import com.anshkapil.linkedInProject.postsService.repository.PostLikeRepository;
import com.anshkapil.linkedInProject.postsService.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostLikeService {

    private final PostLikeRepository postLikeRepository;
    private final PostRepository postRepository;
    private final ModelMapper modelMapper;
    private final KafkaTemplate<Long, PostLiked> postLikedKafkaTemplate;

    @Transactional
    public void likePost(Long postId) {
        Long userId = AuthContextHolder.getCurrentUserId();
        log.info("User with ID: {} liking the post with ID: {}",userId,postId);

        Post post = postRepository.findById(postId).orElseThrow(
                () -> new ResourceNotFoundException("Post not found with ID: "+postId)
        );

        boolean hasAlreadyLiked = postLikeRepository.existsByUserIdAndPostId(userId,postId);

        if(hasAlreadyLiked) throw new BadRequestException("Cannot like the post again");

        PostLike postLike = new PostLike();
        postLike.setPostId(postId);
        postLike.setUserId(userId);
        try {
            postLikeRepository.saveAndFlush(postLike);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("Cannot like the post again");
        }

        // TODO: send notification to owner of post
        PostLiked postLiked = PostLiked.builder()
                .postId(postId)
                .likedByUserId(userId)
                .ownerUserId(post.getUserId())
                .build();

        postLikedKafkaTemplate.send("post_liked_topic",postLiked);
    }

    @Transactional
    public void unlikePost(Long postId) {
        Long userId = AuthContextHolder.getCurrentUserId();
        log.info("User with ID: {} unliking the post with ID: {}",userId,postId);

        postRepository.findById(postId).orElseThrow(
                () -> new ResourceNotFoundException("Post not found with ID: "+postId)
        );

        boolean hasAlreadyLiked = postLikeRepository.existsByUserIdAndPostId(userId,postId);

        if(!hasAlreadyLiked) throw new BadRequestException("Cannot unlike the post again");

        postLikeRepository.deleteByUserIdAndPostId(userId,postId);
    }
}
