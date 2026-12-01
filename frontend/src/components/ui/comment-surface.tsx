import type { ReactNode } from 'react'
import { Box } from '@chakra-ui/react'

/**
 * The box a comment is drawn in: support staff's public comments on a sheet
 * under an ink edge, the customer's on a card under a hairline, and an internal
 * note on amber paper under a dashed amber edge, so a note is set apart as not
 * public, never as trouble. `data-internal` carries which one it is.
 */
export function CommentSurface(props: {
  internal: boolean
  fromSupport: boolean
  as?: 'li' | 'div'
  children: ReactNode
}) {
  return (
    <Box
      as={props.as ?? 'div'}
      data-internal={props.internal}
      borderWidth="ink"
      borderStyle={props.internal ? 'dashed' : 'solid'}
      borderColor={
        props.internal ? 'amber.border' : props.fromSupport ? 'border.control' : 'border'
      }
      borderRadius="control"
      bg={props.internal ? 'amber.subtle' : props.fromSupport ? 'bg.panel' : 'bg.subtle'}
      px="16px"
      py="12px"
    >
      {props.children}
    </Box>
  )
}
