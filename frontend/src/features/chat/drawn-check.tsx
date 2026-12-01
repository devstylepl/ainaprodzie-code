import { chakra } from '@chakra-ui/react'
import { drawIn, settleIn } from './chat-motion.ts'

/** A 12px check in the current colour that draws itself once: a finished step, a written action. */
export function DrawnCheck() {
  return (
    <chakra.svg
      viewBox="0 0 12 12"
      w="12px"
      h="12px"
      fill="none"
      flexShrink={0}
      aria-hidden
      {...settleIn}
    >
      <chakra.path
        d="M2.5 6.25 5 8.75 9.5 3.5"
        pathLength={1}
        stroke="currentColor"
        strokeWidth="1.75"
        strokeLinecap="round"
        strokeLinejoin="round"
        {...drawIn}
      />
    </chakra.svg>
  )
}
